package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;

/**
 * Live integration test executing real presigned upload against running MinIO container.
 */
@Tag("integration")
class MinioLiveIntegrationTest extends IntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired S3StorageAdapter storageAdapter;

    private UUID destinationId;

    @BeforeEach
    void setUp() {
        boolean minioReachable = isMinioReachable();
        if (Boolean.getBoolean("hanoilens.minio.required")) {
            assertThat(minioReachable).as("MinIO must be running on localhost:9000 for the required live test").isTrue();
        } else {
            Assumptions.assumeTrue(minioReachable, "MinIO is not reachable on localhost:9000, skipping live S3 tests.");
        }

        destinationId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, 'Chùa Một Cột', 'Ba Đình', 'CIRCLE', 21.0358, 105.8335, 200, 'PUBLISHED',
                        'Historic Buddhist temple.', 'CENTRAL', true)
                """, destinationId, "cmc-" + destinationId);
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
    @DisplayName("End-to-End MinIO: Create upload -> HTTP PUT to real MinIO -> Complete -> Query photo")
    void fullUploadCycleWithRealMinio() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        byte[] imageBytes = "SIMULATED_JPEG_IMAGE_CONTENT_FOR_HANOILENS_TEST".getBytes();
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

        // 3. Confirm completion via Spring Boot API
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

        // 4. Verify photo retrieval
        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(photoId))
                .andExpect(jsonPath("$.data.status").value("PROCESSING"));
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
        byte[] bytes = "T22 wrong-key upload fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8);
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
}
