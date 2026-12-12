package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import vn.edu.usth.hanoilens.modules.media.PhotoValidated;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.service.ImageValidationException;

/**
 * End-to-end flow tests for media presigned upload session, completion, and post-upload image validation
 * (Tasks T22 & T23). Verifies server key generation, presigned PUT URL, idempotency, BOLA rejection,
 * validator invocation on completed uploads, rejection of malicious/invalid files, and downstream gating.
 */
@Import(MediaFlowTest.PhotoValidatedCaptureConfig.class)
@TestPropertySource(properties = "hanoilens.media.async-processing-enabled=false")
class MediaFlowTest extends IntegrationTestBase {

    private static final String SHA256_BASE64 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    @TestConfiguration
    static class PhotoValidatedCaptureConfig {
        @Bean
        PhotoValidatedRecorder photoValidatedRecorder() {
            return new PhotoValidatedRecorder();
        }
    }

    static class PhotoValidatedRecorder {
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
    @Autowired PhotoValidatedRecorder validatedRecorder;

    @MockBean S3StorageAdapter storageAdapter;

    private UUID destinationId;
    private byte[] validJpegBytes;

    @BeforeEach
    void setUp() throws IOException {
        validatedRecorder.clear();
        validJpegBytes = createSampleImageBytes("jpeg", 80, 60);

        destinationId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, ?, 'Đống Đa', 'CIRCLE', 21.028511, 105.835536, 250, 'PUBLISHED',
                        'A historic complex.', 'CENTRAL', true)
                """, destinationId, "vm-" + destinationId, "Media test heritage " + destinationId);

        when(storageAdapter.generatePresignedPutUrl(any(), any(), any(), any(Duration.class)))
                .thenReturn("http://10.0.2.2:9000/presigned-put-url");
        when(storageAdapter.getStorageUri(any()))
                .thenAnswer(inv -> "s3://hanoilens-media/" + inv.getArgument(0));
        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength(4096L).contentType("image/jpeg").checksumSHA256(SHA256_BASE64).build()));
        when(storageAdapter.getObjectBytes(any(), anyLong())).thenReturn(Optional.of(validJpegBytes));
    }

    private String newUserToken() throws Exception {
        String email = "media-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/v1/auth/register").with(freshClient()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"displayName\":\"MediaTester\",\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isCreated());
        String body = mvc.perform(post("/v1/auth/login").with(freshClient()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).at("/data/accessToken").asText();
    }

    private String startVisit(String token) throws Exception {
        String body = mvc.perform(post("/v1/destinations/" + destinationId + "/arrival-checks")
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"position\":{\"latitude\":21.028511,\"longitude\":105.835536},"
                                + "\"accuracyMeters\":10,\"observedAt\":\"" + Instant.now() + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String arrivalCheckId = json.readTree(body).at("/data/id").asText();

        String visitBody = mvc.perform(post("/v1/visits").header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "start-" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationId\":\"" + destinationId + "\",\"arrivalCheckId\":\"" + arrivalCheckId
                                + "\",\"locationPrecision\":\"DESTINATION\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(visitBody).at("/data/id").asText();
    }

    private String createAndCompleteUpload(String token, String visitId, String fileName, String contentType, long sizeBytes)
            throws Exception {
        String createResp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "upl-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "%s",
                                  "contentType": "%s",
                                  "sizeBytes": %d,
                                  "sha256": "%s",
                                  "locationPrecision": "DESTINATION"
                                }
                                """.formatted(visitId, fileName, contentType, sizeBytes, SHA256_BASE64)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String uploadId = json.readTree(createResp).at("/data/uploadId").asText();

        String completeResp = mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "comp-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.id").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        return json.readTree(completeResp).at("/data/id").asText();
    }

    @Test
    @DisplayName("TM-3.1 / TM-3.2 / T23: Create upload, complete idempotency, validate JPEG and emit PhotoValidated")
    void uploadSessionAndCompleteFlow() throws Exception {
        String tokenUserA = newUserToken();
        String tokenUserB = newUserToken();
        String visitIdA = startVisit(tokenUserA);

        // 1. Cross-user attempt (BOLA): User B tries to create upload session against User A's visit
        mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + tokenUserB)
                        .header("Idempotency-Key", "upl-bola-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "photo.jpg",
                                  "contentType": "image/jpeg",
                                  "sizeBytes": 2048,
                                  "sha256": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                                  "capturedAt": "2026-11-25T10:00:00Z",
                                  "locationPrecision": "DESTINATION"
                                }
                                """.formatted(visitIdA)))
                .andExpect(status().isNotFound());

        // 2. Legitimate User A creates upload session
        String key = "upl-" + UUID.randomUUID();
        String createPayload = """
                {
                  "visitId": "%s",
                  "fileName": "my_camera_shot.jpg",
                  "contentType": "image/jpeg",
                  "sizeBytes": 4096,
                  "sha256": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                  "capturedAt": "2026-11-25T10:00:00Z",
                  "locationPrecision": "DESTINATION"
                }
                """.formatted(visitIdA);

        String createResp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + tokenUserA)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.uploadId").isNotEmpty())
                .andExpect(jsonPath("$.data.uploadUrl").value("http://10.0.2.2:9000/presigned-put-url"))
                .andExpect(jsonPath("$.data.method").value("PUT"))
                .andExpect(jsonPath("$.data.requiredHeaders.Content-Type").value("image/jpeg"))
                .andExpect(jsonPath("$.data.requiredHeaders.x-amz-checksum-sha256").value(SHA256_BASE64))
                .andReturn().getResponse().getContentAsString();

        JsonNode uploadData = json.readTree(createResp).get("data");
        String uploadId = uploadData.get("uploadId").asText();

        // 3. Repeat request with same Idempotency-Key returns cached identical response
        mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + tokenUserA)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.uploadId").value(uploadId));

        // 4. Cross-user complete attempt (BOLA): User B tries to complete User A's upload
        mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + tokenUserB)
                        .header("Idempotency-Key", "comp-bola-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());

        // 5. User A completes upload successfully -> returns 202 Photo with PROCESSING status
        String compKey = "comp-" + UUID.randomUUID();
        String completeResp = mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + tokenUserA)
                        .header("Idempotency-Key", compKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.id").isNotEmpty())
                .andExpect(jsonPath("$.data.status").value("PROCESSING"))
                .andExpect(jsonPath("$.data.visitId").value(visitIdA))
                .andReturn().getResponse().getContentAsString();

        String photoId = json.readTree(completeResp).at("/data/id").asText();
        assertThat(photoId).isNotBlank();

        // Verify bounded S3 object read ran, valid object was kept, and PhotoValidated was emitted downstream
        verify(storageAdapter).getObjectBytes(any(), eq(MediaProperties.DEFAULT_MAX_FILE_BYTES));
        verify(storageAdapter, never()).deleteObject(any());
        assertThat(validatedRecorder.events()).hasSize(1);
        PhotoValidated validatedEvent = validatedRecorder.events().get(0);
        assertThat(validatedEvent.photoId().toString()).isEqualTo(photoId);
        assertThat(validatedEvent.detectedContentType()).isEqualTo("image/jpeg");
        assertThat(validatedEvent.width()).isEqualTo(80);
        assertThat(validatedEvent.height()).isEqualTo(60);

        // 6. Repeated complete request (idempotency): returns original photo without duplicate validation
        mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + tokenUserA)
                        .header("Idempotency-Key", "comp-repeat-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.id").value(photoId))
                .andExpect(jsonPath("$.data.status").value("PROCESSING"));
        assertThat(validatedRecorder.events()).hasSize(1);

        // 7. Poll GET /v1/photos/{id} returns photo with status PROCESSING and no errorCode
        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + tokenUserA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(photoId))
                .andExpect(jsonPath("$.data.status").value("PROCESSING"))
                .andExpect(jsonPath("$.data.errorCode").doesNotExist());

        // 8. BOLA: User B cannot GET User A's photo
        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + tokenUserB))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("T23 Flow: Malicious disguised script fails validation (FAILED / UNSUPPORTED_MEDIA_TYPE) and blocks downstream")
    void maliciousScriptUpload_markedFailedAndBlocksDownstream() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);
        byte[] maliciousScript = "#!/bin/sh\nrm -rf /\n".getBytes(StandardCharsets.UTF_8);

        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength((long) maliciousScript.length)
                .contentType("image/jpeg")
                .checksumSHA256(SHA256_BASE64)
                .build()));
        when(storageAdapter.getObjectBytes(any(), anyLong())).thenReturn(Optional.of(maliciousScript));

        String photoId = createAndCompleteUpload(token, visitId, "shell.jpg", "image/jpeg", maliciousScript.length);

        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(photoId))
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.errorCode").value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(jsonPath("$.data.thumbnailAssetUrl").doesNotExist())
                .andExpect(jsonPath("$.data.processedAt").doesNotExist());

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT processing_status, processing_error_code, thumbnail_asset_url FROM photos WHERE id = ?",
                UUID.fromString(photoId));
        assertThat(row.get("processing_status")).isEqualTo("FAILED");
        assertThat(row.get("processing_error_code")).isEqualTo("UNSUPPORTED_MEDIA_TYPE");
        assertThat(row.get("thumbnail_asset_url")).isNull();
        verify(storageAdapter).deleteObject(any());
        assertThat(validatedRecorder.events()).isEmpty();
    }

    @Test
    @DisplayName("T23 Flow: Polyglot payload (JPEG magic + HTML) marks photo FAILED (INVALID_IMAGE) and blocks downstream")
    void polyglotUpload_markedFailedWithInvalidImage() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        byte[] polyglot = new byte[3 + html.length];
        polyglot[0] = (byte) 0xFF;
        polyglot[1] = (byte) 0xD8;
        polyglot[2] = (byte) 0xFF;
        System.arraycopy(html, 0, polyglot, 3, html.length);

        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength((long) polyglot.length)
                .contentType("image/jpeg")
                .checksumSHA256(SHA256_BASE64)
                .build()));
        when(storageAdapter.getObjectBytes(any(), anyLong())).thenReturn(Optional.of(polyglot));

        String photoId = createAndCompleteUpload(token, visitId, "polyglot.jpg", "image/jpeg", polyglot.length);

        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.errorCode").value("INVALID_IMAGE"));

        assertThat(validatedRecorder.events()).isEmpty();
    }

    @Test
    @DisplayName("T23 Flow: PNG decompression bomb marks photo FAILED (IMAGE_DIMENSIONS_EXCEEDED) without OOM")
    void decompressionBombUpload_markedFailedWithDimensionsExceeded() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);
        byte[] bombHeader = buildMinimalPngHeader(20_000, 20_000);

        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength((long) bombHeader.length)
                .contentType("image/png")
                .checksumSHA256(SHA256_BASE64)
                .build()));
        when(storageAdapter.getObjectBytes(any(), anyLong())).thenReturn(Optional.of(bombHeader));

        String photoId = createAndCompleteUpload(token, visitId, "bomb.png", "image/png", bombHeader.length);

        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.errorCode").value("IMAGE_DIMENSIONS_EXCEEDED"));

        assertThat(validatedRecorder.events()).isEmpty();
    }

    @Test
    @DisplayName("T23 Flow: JPEG decompression bomb marks photo FAILED (IMAGE_DIMENSIONS_EXCEEDED) without OOM")
    void jpegDecompressionBombUpload_markedFailedWithDimensionsExceeded() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);
        byte[] jpegBomb = buildJpegDecompressionBomb(20_000, 20_000);

        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength((long) jpegBomb.length)
                .contentType("image/jpeg")
                .checksumSHA256(SHA256_BASE64)
                .build()));
        when(storageAdapter.getObjectBytes(any(), anyLong())).thenReturn(Optional.of(jpegBomb));

        String photoId = createAndCompleteUpload(token, visitId, "bomb.jpg", "image/jpeg", jpegBomb.length);

        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.errorCode").value("IMAGE_DIMENSIONS_EXCEEDED"));

        assertThat(validatedRecorder.events()).isEmpty();
    }

    @Test
    @DisplayName("T23 Flow: Oversized object rejected by bounded S3 reader marks photo FAILED (TOO_LARGE) without 500")
    void oversizedObjectRead_markedFailedWithTooLarge() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        when(storageAdapter.getObjectBytes(any(), anyLong()))
                .thenThrow(ImageValidationException.tooLarge("Object exceeds maximum allowed byte size."));

        String photoId = createAndCompleteUpload(token, visitId, "huge.jpg", "image/jpeg", 4096);

        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.errorCode").value("TOO_LARGE"));

        assertThat(validatedRecorder.events()).isEmpty();
    }

    @Test
    @DisplayName("T23 Flow: Creating upload with sizeBytes > 25 MB returns consistent 413 TOO_LARGE")
    void createUpload_oversizedSizeBytesReturns413TooLarge() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "upl-oversize-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "too_big.jpg",
                                  "contentType": "image/jpeg",
                                  "sizeBytes": 26214401,
                                  "sha256": "%s",
                                  "locationPrecision": "DESTINATION"
                                }
                                """.formatted(visitId, SHA256_BASE64)))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error.code").value("TOO_LARGE"));
    }

    @Test
    @DisplayName("Idempotency: Reusing Idempotency-Key with different payload is rejected")
    void idempotencyKey_conflictOnDifferingPayload() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);
        String key = "idem-conflict-" + UUID.randomUUID();

        String payload1 = """
                {
                  "visitId": "%s",
                  "fileName": "pic1.jpg",
                  "contentType": "image/jpeg",
                  "sizeBytes": 1024,
                  "sha256": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                  "locationPrecision": "DESTINATION"
                }
                """.formatted(visitId);

        mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload1))
                .andExpect(status().isCreated());

        String payload2 = """
                {
                  "visitId": "%s",
                  "fileName": "pic2_different.jpg",
                  "contentType": "image/jpeg",
                  "sizeBytes": 2048,
                  "sha256": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                  "locationPrecision": "DESTINATION"
                }
                """.formatted(visitId);

        mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload2))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    @DisplayName("Complete upload rejects with 400 OBJECT_NOT_FOUND when S3 binary does not exist")
    void completeUpload_missingObjectRejected() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        String createResp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "upl-missing-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "missing.jpg",
                                  "contentType": "image/jpeg",
                                  "sizeBytes": 1024,
                                  "sha256": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                                  "locationPrecision": "DESTINATION"
                                }
                                """.formatted(visitId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String uploadId = json.readTree(createResp).at("/data/uploadId").asText();

        // Simulate S3 object missing
        when(storageAdapter.headObject(any())).thenReturn(Optional.empty());

        mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "comp-missing-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OBJECT_NOT_FOUND"));
    }

    private static byte[] createSampleImageBytes(String format, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(45, 110, 175));
            g.fillRect(0, 0, width, height);
            g.setColor(new Color(230, 190, 70));
            g.fillOval(8, 8, Math.max(8, width - 16), Math.max(8, height - 16));
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, format, out)).isTrue();
        return out.toByteArray();
    }

    private static byte[] buildMinimalPngHeader(int width, int height) {
        byte[] signature = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] chunkType = {'I', 'H', 'D', 'R'};
        ByteBuffer ihdrData = ByteBuffer.allocate(13);
        ihdrData.putInt(width);
        ihdrData.putInt(height);
        ihdrData.put((byte) 8);
        ihdrData.put((byte) 2);
        ihdrData.put((byte) 0);
        ihdrData.put((byte) 0);
        ihdrData.put((byte) 0);
        byte[] dataBytes = ihdrData.array();

        CRC32 crc = new CRC32();
        crc.update(chunkType);
        crc.update(dataBytes);

        ByteBuffer png = ByteBuffer.allocate(signature.length + 4 + 4 + dataBytes.length + 4);
        png.put(signature);
        png.putInt(dataBytes.length);
        png.put(chunkType);
        png.put(dataBytes);
        png.putInt((int) crc.getValue());
        return png.array();
    }

    private static byte[] buildJpegDecompressionBomb(int width, int height) throws IOException {
        byte[] jpeg = createSampleImageBytes("jpeg", 16, 16);
        int i = 2;
        while (i + 3 < jpeg.length) {
            if ((jpeg[i] & 0xFF) != 0xFF) {
                break;
            }
            while (i < jpeg.length && (jpeg[i] & 0xFF) == 0xFF) {
                i++;
            }
            if (i >= jpeg.length) {
                break;
            }
            int marker = jpeg[i] & 0xFF;
            if (marker == 0xD9 || marker == 0xDA) {
                break;
            }
            int segmentLen = ((jpeg[i + 1] & 0xFF) << 8) | (jpeg[i + 2] & 0xFF);
            if (marker == 0xC0 || marker == 0xC2) {
                jpeg[i + 4] = (byte) ((height >> 8) & 0xFF);
                jpeg[i + 5] = (byte) (height & 0xFF);
                jpeg[i + 6] = (byte) ((width >> 8) & 0xFF);
                jpeg[i + 7] = (byte) (width & 0xFF);
                return jpeg;
            }
            i += 1 + segmentLen;
        }
        throw new IllegalStateException("SOF marker not found in sample JPEG.");
    }
}
