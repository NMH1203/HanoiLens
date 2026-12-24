package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.GpsDirectory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import vn.edu.usth.hanoilens.modules.media.PhotoValidated;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;

/**
 * Live integration test executing real presigned uploads and post-upload image validation
 * against a running MinIO container (Tasks T22 & T23).
 */
@Tag("integration")
@Import(MinioLiveIntegrationTest.LivePhotoValidatedCaptureConfig.class)
class MinioLiveIntegrationTest extends IntegrationTestBase {

    @TestConfiguration
    static class LivePhotoValidatedCaptureConfig {
        @Bean
        LivePhotoValidatedRecorder livePhotoValidatedRecorder() {
            return new LivePhotoValidatedRecorder();
        }
    }

    static class LivePhotoValidatedRecorder {
        private final List<PhotoValidated> events = new CopyOnWriteArrayList<>();

        @EventListener
        void onValidated(PhotoValidated event) {
            events.add(event);
        }

        List<PhotoValidated> events() {
            return List.copyOf(events);
        }

        void clear() {
            events.clear();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired S3StorageAdapter storageAdapter;
    @Autowired LivePhotoValidatedRecorder validatedRecorder;

    private UUID destinationId;

    @BeforeEach
    void setUp() {
        validatedRecorder.clear();

        boolean minioReachable = isMinioReachable();
        if (Boolean.getBoolean("hanoilens.minio.required")) {
            assertThat(minioReachable).as("MinIO must be running on localhost:9000 for the required live test").isTrue();
        } else {
            Assumptions.assumeTrue(minioReachable, "MinIO is not reachable on localhost:9000, skipping live S3 tests.");
        }

        // A throw-away site, not featured and not named like a real one: when HANOILENS_TEST_DB_URL points at a shared
        // database, a featured "Chùa Một Cột" per test used to pile up on the Home screen (see tearDown()).
        destinationId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, 'MinioLive test site', 'Ba Đình', 'CIRCLE', 21.0358, 105.8335, 200, 'PUBLISHED',
                        'Historic Buddhist temple.', 'CENTRAL', false)
                """, destinationId, "cmc-" + destinationId);
    }

    /**
     * Hides the row instead of deleting it: visits, photos and upload sessions created by the test reference it
     * (foreign keys), and DRAFT keeps it out of every public endpoint.
     */
    @AfterEach
    void tearDown() {
        if (destinationId != null) {
            jdbc.update("UPDATE destinations SET status = 'DRAFT', is_featured = false WHERE id = ?", destinationId);
        }
    }

    private static boolean isMinioReachable() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", 9000), 1000);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String newUserToken() throws Exception {
        String email = "minio-live-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/v1/auth/register").with(freshClient()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"displayName\":\"MinioTester\",\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isCreated());
        String body = mvc.perform(post("/v1/auth/login").with(freshClient()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).at("/data/accessToken").asText();
    }

    private String startVisit(String token) throws Exception {
        String body = mvc.perform(post("/v1/destinations/" + destinationId + "/arrival-checks")
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"position\":{\"latitude\":21.0358,\"longitude\":105.8335},"
                                + "\"accuracyMeters\":10,\"observedAt\":\"" + Instant.now() + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String arrivalCheckId = json.readTree(body).at("/data/id").asText();

        String visitBody = mvc.perform(post("/v1/visits").header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "start-minio-" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationId\":\"" + destinationId + "\",\"arrivalCheckId\":\"" + arrivalCheckId
                                + "\",\"locationPrecision\":\"EXACT\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(visitBody).at("/data/id").asText();
    }

    @Test
    @DisplayName("End-to-End MinIO: Valid JPEG PUT -> Complete -> Validator decodes from MinIO & emits PhotoValidated")
    void fullUploadCycleWithRealMinio() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        byte[] imageBytes = createSampleJpeg(100, 80);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        String sha256Base64 = Base64.getEncoder().encodeToString(md.digest(imageBytes));

        // 1. Create upload session via Spring Boot API
        String createResp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "upl-minio-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "live_test_photo.jpg",
                                  "contentType": "image/jpeg",
                                  "sizeBytes": %d,
                                  "sha256": "%s",
                                  "locationPrecision": "EXACT"
                                }
                                """.formatted(visitId, imageBytes.length, sha256Base64)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.uploadId").isNotEmpty())
                .andExpect(jsonPath("$.data.uploadUrl").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        JsonNode data = json.readTree(createResp).get("data");
        String uploadId = data.get("uploadId").asText();
        String uploadUrl = data.get("uploadUrl").asText();
        Instant expiresAt = Instant.parse(data.get("expiresAt").asText());
        long responseExpirySeconds = java.time.Duration.between(Instant.now(), expiresAt).toSeconds();
        assertThat(responseExpirySeconds).isBetween(298L, 600L);
        String signedExpiry = java.util.Arrays.stream(URI.create(uploadUrl).getRawQuery().split("&"))
                .filter(parameter -> parameter.startsWith("X-Amz-Expires="))
                .map(parameter -> parameter.substring("X-Amz-Expires=".length()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Presigned URL has no X-Amz-Expires parameter"));
        assertThat(Long.parseLong(signedExpiry)).isBetween(300L, 600L);

        // 2. Perform HTTP PUT directly to MinIO using the presigned URL
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest putRequest = HttpRequest.newBuilder()
                .uri(URI.create(uploadUrl))
                .header("Content-Type", "image/jpeg")
                .header("x-amz-checksum-sha256", sha256Base64)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(imageBytes))
                .build();

        HttpResponse<String> putResponse = client.send(putRequest, HttpResponse.BodyHandlers.ofString());
        assertThat(putResponse.statusCode()).isEqualTo(200);

        // 3. Confirm completion via Spring Boot API (triggers post-commit validation from real MinIO)
        String completeResp = mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "comp-minio-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.id").isNotEmpty())
                .andExpect(jsonPath("$.data.status").value("PROCESSING"))
                .andReturn().getResponse().getContentAsString();

        String photoId = json.readTree(completeResp).at("/data/id").asText();

        // 4. Poll GET /v1/photos/{id} until async T24 processing transitions PROCESSING -> READY
        JsonNode readyPhoto = awaitReadyPhoto(token, photoId, java.time.Duration.ofSeconds(10));
        assertThat(readyPhoto.get("id").asText()).isEqualTo(photoId);
        assertThat(readyPhoto.get("status").asText()).isEqualTo("READY");
        assertThat(readyPhoto.get("processedAt").asText()).isNotBlank();
        String signedThumbUrl = readyPhoto.get("thumbnailAssetUrl").asText();
        String signedPreviewUrl = readyPhoto.get("previewAssetUrl").asText();
        // API must expose short-lived presigned HTTP GET URLs, never raw s3:// keys
        assertThat(signedThumbUrl).startsWith("http://").doesNotStartWith("s3://").contains("X-Amz-Signature=");
        assertThat(signedPreviewUrl).startsWith("http://").doesNotStartWith("s3://").contains("X-Amz-Signature=");
        assertThat(readyPhoto.has("errorCode")).isFalse();

        assertThat(validatedRecorder.events()).hasSize(1);
        PhotoValidated validated = validatedRecorder.events().get(0);
        assertThat(validated.photoId().toString()).isEqualTo(photoId);
        assertThat(validated.detectedContentType()).isEqualTo("image/jpeg");
        assertThat(validated.width()).isEqualTo(100);
        assertThat(validated.height()).isEqualTo(80);
        assertThat(storageAdapter.doesObjectExist(validated.objectKey())).isTrue();

        // Confirm derived thumbnail is downloadable via the presigned GET URL and contains zero EXIF/GPS
        HttpResponse<byte[]> thumbDownload = client.send(
                HttpRequest.newBuilder(URI.create(signedThumbUrl)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(thumbDownload.statusCode()).isEqualTo(200);
        Metadata thumbMeta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(thumbDownload.body()));
        assertThat(thumbMeta.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
        assertThat(thumbMeta.getDirectoriesOfType(ExifIFD0Directory.class)).isEmpty();

        HttpResponse<byte[]> previewDownload = client.send(
                HttpRequest.newBuilder(URI.create(signedPreviewUrl)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(previewDownload.statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("End-to-End MinIO (T23): Disguised script PUT -> Complete -> Validator rejects as FAILED (UNSUPPORTED_MEDIA_TYPE)")
    void maliciousUploadIsRejectedAsFailedOnRealMinio() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        byte[] maliciousBytes = "#!/bin/sh\necho pwned\n".getBytes(StandardCharsets.UTF_8);
        String sha256Base64 = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(maliciousBytes));

        String createResp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "upl-minio-bad-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "fake_photo.jpg",
                                  "contentType": "image/jpeg",
                                  "sizeBytes": %d,
                                  "sha256": "%s",
                                  "locationPrecision": "EXACT"
                                }
                                """.formatted(visitId, maliciousBytes.length, sha256Base64)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        JsonNode data = json.readTree(createResp).get("data");
        String uploadId = data.get("uploadId").asText();
        String uploadUrl = data.get("uploadUrl").asText();

        HttpResponse<String> putResponse = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(uploadUrl))
                        .header("Content-Type", "image/jpeg")
                        .header("x-amz-checksum-sha256", sha256Base64)
                        .PUT(HttpRequest.BodyPublishers.ofByteArray(maliciousBytes))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(putResponse.statusCode()).isEqualTo(200);

        String completeResp = mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "comp-minio-bad-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        String photoId = json.readTree(completeResp).at("/data/id").asText();

        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(photoId))
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.errorCode").value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(jsonPath("$.data.thumbnailAssetUrl").doesNotExist());

        String objectKey = jdbc.queryForObject(
                "SELECT object_key FROM upload_sessions WHERE id = ?",
                String.class,
                UUID.fromString(uploadId));
        assertThat(storageAdapter.doesObjectExist(objectKey)).isFalse();
        assertThat(validatedRecorder.events()).isEmpty();
    }

    @Test
    @DisplayName("End-to-End MinIO: Complete without PUT fails with 400 OBJECT_NOT_FOUND")
    void completeWithoutPutFailsOnRealMinio() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        String createResp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "upl-minio-skip-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "skipped_upload.jpg",
                                  "contentType": "image/jpeg",
                                  "sizeBytes": 1024,
                                  "sha256": "LPJNul+wow4m6DsqxbninhsWHlwfp0JecwQzYpOLmCQ=",
                                  "locationPrecision": "EXACT"
                                }
                                """.formatted(visitId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String uploadId = json.readTree(createResp).at("/data/uploadId").asText();

        // Calling complete without having uploaded the binary to MinIO must fail with 400 OBJECT_NOT_FOUND
        mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "comp-minio-skip-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OBJECT_NOT_FOUND"));
    }

    @Test
    @DisplayName("End-to-End MinIO: Tampering with the server-generated key invalidates the presigned URL")
    void tamperedObjectKeyIsRejectedByMinio() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);
        byte[] bytes = "T22 wrong-key upload fixture".getBytes(StandardCharsets.UTF_8);
        String checksum = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes));

        String response = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "upl-wrong-key-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"visitId":"%s","fileName":"wrong-key.jpg","contentType":"image/jpeg",
                                 "sizeBytes":%d,"sha256":"%s","locationPrecision":"EXACT"}
                                """.formatted(visitId, bytes.length, checksum)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode data = json.readTree(response).get("data");
        String uploadId = data.get("uploadId").asText();
        String uploadUrl = data.get("uploadUrl").asText();

        int queryStart = uploadUrl.indexOf('?');
        String signedPath = uploadUrl.substring(0, queryStart);
        int lastSlash = signedPath.lastIndexOf('/');
        String tamperedUrl = signedPath.substring(0, lastSlash + 1) + "tampered-" + UUID.randomUUID()
                + uploadUrl.substring(queryStart);
        HttpResponse<String> putResponse = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(tamperedUrl))
                        .header("Content-Type", "image/jpeg")
                        .header("x-amz-checksum-sha256", checksum)
                        .PUT(HttpRequest.BodyPublishers.ofByteArray(bytes))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(putResponse.statusCode()).isBetween(400, 499);

        mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "comp-wrong-key-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OBJECT_NOT_FOUND"));
    }

    private JsonNode awaitReadyPhoto(String token, String photoId, java.time.Duration timeout) throws Exception {
        Instant deadline = Instant.now().plus(timeout);
        JsonNode latest = null;
        while (Instant.now().isBefore(deadline)) {
            String resp = mvc.perform(get("/v1/photos/" + photoId)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            latest = json.readTree(resp).get("data");
            String status = latest.get("status").asText();
            if ("READY".equals(status) || "FAILED".equals(status)) {
                return latest;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Photo " + photoId + " did not reach READY/FAILED within " + timeout + "; last=" + latest);
    }

    private static byte[] createSampleJpeg(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(30, 105, 170));
            g.fillRect(0, 0, width, height);
            g.setColor(new Color(240, 200, 60));
            g.fillOval(12, 12, width - 24, height - 24);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, "jpeg", out)).isTrue();
        return out.toByteArray();
    }
}
