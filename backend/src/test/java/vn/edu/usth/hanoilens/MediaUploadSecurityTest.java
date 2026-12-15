package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import com.drew.metadata.iptc.IptcDirectory;
import com.drew.metadata.xmp.XmpDirectory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;

/**
 * Security integration tests for media upload flow (Task T26 / SECURITY.md §3.2 TM-3.1..3.4, §5).
 * Covers malicious/invalid file inputs, closed-visit & future-timestamp guards, expired upload sessions,
 * key/checksum/metadata/idempotency tampering, mass-assignment defense, DTO safety, and cross-user/admin BOLA.
 */
class MediaUploadSecurityTest extends IntegrationTestBase {

    private static final String VALID_SHA256 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String TAMPERED_SHA256 = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
    private static final long MAX_UPLOAD_BYTES = 26_214_400L; // 25 MiB (SECURITY TM-3.3)

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @MockBean S3StorageAdapter storageAdapter;

    private UUID destinationId;
    private byte[] validJpegBytes;

    @BeforeEach
    void setUp() throws IOException {
        validJpegBytes = createSampleJpegBytes(32, 32);
        destinationId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, ?, 'Đống Đa', 'CIRCLE', 21.028511, 105.835536, 250, 'PUBLISHED',
                        'Security test heritage.', 'CENTRAL', true)
                """, destinationId, "sec-dst-" + destinationId, "Security Heritage " + destinationId);

        when(storageAdapter.generatePresignedPutUrl(any(), any(), any(), any(Duration.class)))
                .thenReturn("http://10.0.2.2:9000/presigned-put-url");
        when(storageAdapter.getStorageUri(any()))
                .thenAnswer(inv -> "s3://hanoilens-media/" + inv.getArgument(0));
        when(storageAdapter.toPresignedGetUrl(any(), any(Duration.class)))
                .thenAnswer(inv -> {
                    String uri = inv.getArgument(0);
                    String suffix = uri.endsWith("thumb.jpg") ? "thumb" : "preview";
                    return "http://10.0.2.2:9000/signed-get/" + suffix + "?X-Amz-Signature=mock";
                });
        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength(4096L)
                .contentType("image/jpeg")
                .checksumSHA256(VALID_SHA256)
                .build()));
        when(storageAdapter.getObjectBytes(any(), anyLong())).thenReturn(Optional.of(validJpegBytes));
    }

    private String newUserToken() throws Exception {
        return login(registerUser());
    }

    private String newAdminToken() throws Exception {
        String email = registerUser();
        jdbc.update("UPDATE users SET role = 'ADMIN' WHERE email = ?", email);
        return login(email);
    }

    private String registerUser() throws Exception {
        String email = "sec-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/v1/auth/register").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"SecTester\",\"email\":\"" + email
                                + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isCreated());
        return email;
    }

    private String login(String email) throws Exception {
        String body = mvc.perform(post("/v1/auth/login").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).at("/data/accessToken").asText();
    }

    private UUID subjectOf(String jwt) throws Exception {
        String payload = new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]), StandardCharsets.UTF_8);
        return UUID.fromString(json.readTree(payload).get("sub").asText());
    }

    private String startVisit(String token) throws Exception {
        String body = mvc.perform(post("/v1/destinations/" + destinationId + "/arrival-checks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"position\":{\"latitude\":21.028511,\"longitude\":105.835536},"
                                + "\"accuracyMeters\":10,\"observedAt\":\"" + Instant.now() + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String arrivalCheckId = json.readTree(body).at("/data/id").asText();

        String visitBody = mvc.perform(post("/v1/visits")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "start-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationId\":\"" + destinationId + "\",\"arrivalCheckId\":\"" + arrivalCheckId
                                + "\",\"locationPrecision\":\"DESTINATION\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(visitBody).at("/data/id").asText();
    }

    private String createSession(String token, String visitId, long sizeBytes) throws Exception {
        String resp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "upl-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "valid.jpg",
                                  "contentType": "image/jpeg",
                                  "sizeBytes": %d,
                                  "sha256": "%s",
                                  "locationPrecision": "DESTINATION"
                                }
                                """.formatted(visitId, sizeBytes, VALID_SHA256)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(resp).at("/data/uploadId").asText();
    }

    // =========================================================================
    // 1. MALICIOUS FILE, BOUNDARY & STATE VALIDATION
    // =========================================================================

    @Test
    @DisplayName("Malicious File: Reject dangerous or unsupported MIME types with 422 VALIDATION_ERROR")
    void rejectUnsupportedAndDangerousMimeTypes() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        String[] dangerousTypes = {
            "application/x-msdownload",
            "image/svg+xml",
            "text/html",
            "application/javascript",
            "image/gif",
            "image/webp"
        };

        for (String mime : dangerousTypes) {
            mvc.perform(post("/v1/media/uploads")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", "mime-" + UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "visitId": "%s",
                                      "fileName": "payload.bin",
                                      "contentType": "%s",
                                      "sizeBytes": 1024,
                                      "sha256": "%s"
                                    }
                                    """.formatted(visitId, mime, VALID_SHA256)))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.error.details[*].field").value(hasItem("contentType")))
                    .andExpect(jsonPath("$.error.requestId").isNotEmpty());
        }

        verify(storageAdapter, never()).generatePresignedPutUrl(any(), any(), any(), any(Duration.class));
    }

    @Test
    @DisplayName("Malicious File: Reject <=0 bytes with 422 VALIDATION_ERROR and >25MB uploads with 413 TOO_LARGE")
    void rejectInvalidFileSizes() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        long[] nonPositiveSizes = {0L, -100L};
        for (long size : nonPositiveSizes) {
            mvc.perform(post("/v1/media/uploads")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", "size-" + UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "visitId": "%s",
                                      "fileName": "empty.jpg",
                                      "contentType": "image/jpeg",
                                      "sizeBytes": %d,
                                      "sha256": "%s"
                                    }
                                    """.formatted(visitId, size, VALID_SHA256)))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.error.details[*].field").value(hasItem("sizeBytes")))
                    .andExpect(jsonPath("$.error.requestId").isNotEmpty());
        }

        // Declared size > 25 MiB -> 413 TOO_LARGE (MediaExceptionHandler + ImageValidationException)
        mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "size-max-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "bomb.jpg",
                                  "contentType": "image/jpeg",
                                  "sizeBytes": %d,
                                  "sha256": "%s"
                                }
                                """.formatted(visitId, MAX_UPLOAD_BYTES + 1, VALID_SHA256)))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error.code").value("TOO_LARGE"))
                .andExpect(jsonPath("$.error.requestId").isNotEmpty());

        verify(storageAdapter, never()).generatePresignedPutUrl(any(), any(), any(), any(Duration.class));
    }

    @Test
    @DisplayName("Malicious File: Exact 25MB PNG boundary generates server .png objectKey")
    void acceptExact25MbPngBoundary() throws Exception {
        String token = newUserToken();
        UUID ownerId = subjectOf(token);
        String visitId = startVisit(token);

        mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "png-max-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "boundary.png",
                                  "contentType": "image/png",
                                  "sizeBytes": %d,
                                  "sha256": "%s"
                                }
                                """.formatted(visitId, MAX_UPLOAD_BYTES, VALID_SHA256)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.requiredHeaders.Content-Type").value("image/png"));

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(storageAdapter).generatePresignedPutUrl(
                keyCaptor.capture(), eq("image/png"), eq(VALID_SHA256), any(Duration.class));
        assertThat(keyCaptor.getValue())
                .startsWith("photos/" + ownerId + "/")
                .endsWith(".png")
                .doesNotContain("boundary");
    }

    @Test
    @DisplayName("Malicious File: Path traversal in fileName is neutralized; blank/oversized fileName rejected with 422")
    void sanitizePathTraversalAndRejectInvalidFileNames() throws Exception {
        String token = newUserToken();
        UUID ownerId = subjectOf(token);
        String visitId = startVisit(token);

        String[] traversalNames = {
            "../../../../etc/passwd.jpg",
            "..\\\\..\\\\Windows\\\\System32\\\\cmd.exe.jpg"
        };

        for (String name : traversalNames) {
            String resp = mvc.perform(post("/v1/media/uploads")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", "traversal-" + UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "visitId": "%s",
                                      "fileName": "%s",
                                      "contentType": "image/jpeg",
                                      "sizeBytes": 2048,
                                      "sha256": "%s"
                                    }
                                    """.formatted(visitId, name, VALID_SHA256)))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();

            assertThat(resp)
                    .doesNotContain("..")
                    .doesNotContain("passwd")
                    .doesNotContain("Windows")
                    .doesNotContain("cmd.exe")
                    .doesNotContain("objectKey");
        }

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(storageAdapter, times(2)).generatePresignedPutUrl(
                keyCaptor.capture(), eq("image/jpeg"), eq(VALID_SHA256), any(Duration.class));
        assertThat(keyCaptor.getAllValues()).allSatisfy(key -> assertThat(key)
                .startsWith("photos/" + ownerId + "/")
                .endsWith(".jpg")
                .doesNotContain("..")
                .doesNotContain("\\"));

        for (String badName : new String[] {"", "   ", "a".repeat(256)}) {
            mvc.perform(post("/v1/media/uploads")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", "badname-" + UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "visitId": "%s",
                                      "fileName": "%s",
                                      "contentType": "image/jpeg",
                                      "sizeBytes": 2048,
                                      "sha256": "%s"
                                    }
                                    """.formatted(visitId, badName, VALID_SHA256)))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.error.details[*].field").value(hasItem("fileName")));
        }
    }

    @Test
    @DisplayName("State & Input Guard: Reject upload to ENDED visit (409 VISIT_ALREADY_CLOSED) and future capturedAt (400 INVALID_CAPTURED_AT)")
    void rejectClosedVisitAndFutureCapturedAt() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        // 1. Future capturedAt beyond 2-minute tolerance on an open visit -> 400 INVALID_CAPTURED_AT
        mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "future-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "future.jpg",
                                  "contentType": "image/jpeg",
                                  "sizeBytes": 2048,
                                  "sha256": "%s",
                                  "capturedAt": "%s"
                                }
                                """.formatted(visitId, VALID_SHA256, Instant.now().plus(Duration.ofMinutes(5)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_CAPTURED_AT"));

        // 2. End the visit, then attempt upload -> 409 VISIT_ALREADY_CLOSED
        mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "end-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted());

        mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "closed-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "after-end.jpg",
                                  "contentType": "image/jpeg",
                                  "sizeBytes": 2048,
                                  "sha256": "%s"
                                }
                                """.formatted(visitId, VALID_SHA256)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("VISIT_ALREADY_CLOSED"));

        Integer sessionCount = jdbc.queryForObject(
                "SELECT count(*) FROM upload_sessions WHERE visit_id = ?", Integer.class, UUID.fromString(visitId));
        assertThat(sessionCount).isZero();
        verify(storageAdapter, never()).generatePresignedPutUrl(any(), any(), any(), any(Duration.class));
    }

    @Test
    @DisplayName("Malicious File (T23): Spoofed PE/MZ executable renamed to .jpg fails validation (FAILED / UNSUPPORTED_MEDIA_TYPE) and is purged from S3")
    void spoofedMagicBytesFailProcessing() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);
        byte[] mzExecutablePayload = new byte[] {0x4D, 0x5A, (byte) 0x90, 0x00, 0x03, 0x00, 0x00, 0x00, 'P', 'E', 0x00, 0x00};

        String uploadId = createSession(token, visitId, mzExecutablePayload.length);
        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength((long) mzExecutablePayload.length)
                .contentType("image/jpeg")
                .checksumSHA256(VALID_SHA256)
                .build()));
        when(storageAdapter.getObjectBytes(any(), anyLong())).thenReturn(Optional.of(mzExecutablePayload));

        String completeResp = mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "mz-comp-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String photoId = json.readTree(completeResp).at("/data/id").asText();

        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.errorCode").value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(jsonPath("$.data.thumbnailAssetUrl").doesNotExist());

        verify(storageAdapter).deleteObject(any());
    }

    @Test
    @DisplayName("Malicious File (T23): Pixel-count decompression bomb (8000x8000 = 64 MP > 40 MP) fails with IMAGE_DIMENSIONS_EXCEEDED and is purged from S3")
    void decompressionBombAndExifStripping() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);
        byte[] pixelBombPng = buildMinimalPngHeader(8_000, 8_000);

        String resp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "bomb-upl-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "pixel-bomb.png",
                                  "contentType": "image/png",
                                  "sizeBytes": %d,
                                  "sha256": "%s",
                                  "locationPrecision": "DESTINATION"
                                }
                                """.formatted(visitId, pixelBombPng.length, VALID_SHA256)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String uploadId = json.readTree(resp).at("/data/uploadId").asText();

        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength((long) pixelBombPng.length)
                .contentType("image/png")
                .checksumSHA256(VALID_SHA256)
                .build()));
        when(storageAdapter.getObjectBytes(any(), anyLong())).thenReturn(Optional.of(pixelBombPng));

        String completeResp = mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "bomb-comp-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String photoId = json.readTree(completeResp).at("/data/id").asText();

        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.errorCode").value("IMAGE_DIMENSIONS_EXCEEDED"))
                .andExpect(jsonPath("$.data.thumbnailAssetUrl").doesNotExist());

        verify(storageAdapter).deleteObject(any());
    }

    @Test
    @DisplayName("Privacy (T24): Derived thumbnail/preview variants strip GPS, camera Make/Model, and serial EXIF metadata")
    void derivedVariantsStripExifMetadata() throws Exception {
        String token = newUserToken();
        UUID ownerId = subjectOf(token);
        String visitId = startVisit(token);

        byte[] jpegWithSensitiveExif = createJpegWithSensitiveExif(400, 240, 6);
        Metadata inputMeta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpegWithSensitiveExif));
        assertThat(inputMeta.getFirstDirectoryOfType(GpsDirectory.class)).isNotNull();
        assertThat(inputMeta.getFirstDirectoryOfType(GpsDirectory.class).getGeoLocation()).isNotNull();
        assertThat(inputMeta.getFirstDirectoryOfType(ExifIFD0Directory.class)
                .getString(ExifIFD0Directory.TAG_MAKE)).isEqualTo("Apple");
        assertThat(inputMeta.getFirstDirectoryOfType(ExifSubIFDDirectory.class)
                .getString(ExifSubIFDDirectory.TAG_BODY_SERIAL_NUMBER)).isEqualTo("SECRET-SERIAL-999");

        Map<String, byte[]> storedDerived = new ConcurrentHashMap<>();
        doAnswer(inv -> {
            storedDerived.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(storageAdapter).putObjectBytes(any(), any(), any());
        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength((long) jpegWithSensitiveExif.length)
                .contentType("image/jpeg")
                .checksumSHA256(VALID_SHA256)
                .build()));
        when(storageAdapter.getObjectBytes(any(), anyLong())).thenReturn(Optional.of(jpegWithSensitiveExif));

        String uploadId = createSession(token, visitId, jpegWithSensitiveExif.length);
        String completeResp = mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "t24-exif-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String photoId = json.readTree(completeResp).at("/data/id").asText();

        JsonNode finalPhoto = awaitReadyPhotoStatus(token, photoId, Duration.ofSeconds(10));
        assertThat(finalPhoto.get("status").asText()).isEqualTo("READY");
        assertThat(finalPhoto.get("thumbnailAssetUrl").asText())
                .startsWith("http://")
                .doesNotContain("s3://");
        assertThat(finalPhoto.get("previewAssetUrl").asText())
                .startsWith("http://")
                .doesNotContain("s3://");
        assertThat(finalPhoto.has("errorCode")).isFalse();

        String thumbKey = "photos/" + ownerId + "/derived/" + photoId + "/thumb.jpg";
        String previewKey = "photos/" + ownerId + "/derived/" + photoId + "/preview.jpg";
        assertThat(storedDerived).containsOnlyKeys(thumbKey, previewKey);

        byte[] thumbBytes = storedDerived.get(thumbKey);
        byte[] previewBytes = storedDerived.get(previewKey);
        assertExifAndSensitiveStringsStripped(thumbBytes);
        assertExifAndSensitiveStringsStripped(previewBytes);

        // Input 400x240 landscape with Orientation=6 must be rotated upright to portrait (height > width)
        BufferedImage thumbImg = ImageIO.read(new ByteArrayInputStream(thumbBytes));
        BufferedImage previewImg = ImageIO.read(new ByteArrayInputStream(previewBytes));
        assertThat(thumbImg).isNotNull();
        assertThat(previewImg).isNotNull();
        assertThat(thumbImg.getHeight()).isGreaterThan(thumbImg.getWidth());
        assertThat(previewImg.getHeight()).isGreaterThan(previewImg.getWidth());

        // Original asset remains immutable under separate key in DB while derived keys point elsewhere
        Map<String, Object> dbRow = jdbc.queryForMap(
                "SELECT original_asset_url, thumbnail_asset_url, preview_asset_url FROM photos WHERE id = ?",
                UUID.fromString(photoId));
        assertThat((String) dbRow.get("thumbnail_asset_url"))
                .endsWith(thumbKey)
                .isNotEqualTo(dbRow.get("original_asset_url"));
        assertThat((String) dbRow.get("preview_asset_url"))
                .endsWith(previewKey)
                .isNotEqualTo(dbRow.get("original_asset_url"));

        verify(storageAdapter, never()).deleteObject(any());
    }

    // =========================================================================
    // 2. EXPIRED UPLOAD SESSION & PRESIGNED WINDOW
    // =========================================================================

    @Test
    @DisplayName("Expiration: Presigned upload session expiry is bounded strictly between 5 and 10 minutes")
    void presignedExpiryIsBoundedBetween5And10Minutes() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        String resp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "ttl-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "ttl.jpg",
                                  "contentType": "image/jpeg",
                                  "sizeBytes": 4096,
                                  "sha256": "%s"
                                }
                                """.formatted(visitId, VALID_SHA256)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.method").value("PUT"))
                .andReturn().getResponse().getContentAsString();

        Instant expiresAt = Instant.parse(json.readTree(resp).at("/data/expiresAt").asText());
        long secondsUntilExpiry = Duration.between(Instant.now(), expiresAt).toSeconds();
        assertThat(secondsUntilExpiry).isBetween(295L, 605L);

        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(storageAdapter).generatePresignedPutUrl(any(), eq("image/jpeg"), eq(VALID_SHA256), ttlCaptor.capture());
        assertThat(ttlCaptor.getValue()).isBetween(Duration.ofMinutes(5), Duration.ofMinutes(10));
    }

    @Test
    @DisplayName("Expiration: Expired session returns 400 UPLOAD_EXPIRED on every replay without creating Photo")
    void rejectCompletionOfExpiredSessionAndReplay() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);
        String uploadId = createSession(token, visitId, 4096L);

        // Force expires_at into the past
        jdbc.update("UPDATE upload_sessions SET expires_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minusSeconds(60)),
                UUID.fromString(uploadId));

        mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "exp-1-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("UPLOAD_EXPIRED"));

        // Replaying with a new Idempotency-Key must still fail with 400 UPLOAD_EXPIRED (never completes)
        mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "exp-2-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("UPLOAD_EXPIRED"));

        UUID createdPhotoId = jdbc.queryForObject(
                "SELECT photo_id FROM upload_sessions WHERE id = ?", UUID.class, UUID.fromString(uploadId));
        assertThat(createdPhotoId).isNull();
        verify(storageAdapter, never()).headObject(any());
    }

    @Test
    @DisplayName("Expiration / State: Non-PENDING (EXPIRED, FAILED) sessions cannot be completed (409 INVALID_UPLOAD_STATE)")
    void rejectCompletionOfNonPendingSessionStates() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        for (String terminalState : new String[] {"EXPIRED", "FAILED"}) {
            String uploadId = createSession(token, visitId, 4096L);
            jdbc.update("UPDATE upload_sessions SET status = ? WHERE id = ?",
                    terminalState, UUID.fromString(uploadId));

            mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", "state-" + UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("INVALID_UPLOAD_STATE"));
        }

        verify(storageAdapter, never()).headObject(any());
    }

    // =========================================================================
    // 3. WRONG KEY, CHECKSUM, METADATA & IDEMPOTENCY TAMPERING
    // =========================================================================

    @Test
    @DisplayName("Wrong Key: Missing or malformed Idempotency-Key and cross-endpoint key reuse are rejected")
    void rejectMissingInvalidAndCrossEndpointReusedIdempotencyKeys() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);
        String validPayload = """
                {
                  "visitId": "%s",
                  "fileName": "nokey.jpg",
                  "contentType": "image/jpeg",
                  "sizeBytes": 1024,
                  "sha256": "%s"
                }
                """.formatted(visitId, VALID_SHA256);

        // Missing Idempotency-Key on /uploads -> 400 IDEMPOTENCY_KEY_REQUIRED
        mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REQUIRED"));

        // Invalid format Idempotency-Key (<8 chars or illegal chars) on /uploads -> 400 IDEMPOTENCY_KEY_INVALID
        for (String badKey : new String[] {"short", "bad key with spaces!"}) {
            mvc.perform(post("/v1/media/uploads")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", badKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(validPayload))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_INVALID"));
        }

        // Create valid session with a known key
        String sharedKey = "shared-key-" + UUID.randomUUID();
        String resp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", sharedKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String uploadId = json.readTree(resp).at("/data/uploadId").asText();

        // Missing Idempotency-Key on /complete -> 400 IDEMPOTENCY_KEY_REQUIRED
        mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REQUIRED"));

        // Invalid Idempotency-Key on /complete -> 400 IDEMPOTENCY_KEY_INVALID
        mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "bad")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_INVALID"));

        // Reusing /uploads Idempotency-Key on /complete -> 422 IDEMPOTENCY_KEY_REUSED
        mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", sharedKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    @DisplayName("Wrong Key: Malformed SHA-256 digests are rejected with 422 VALIDATION_ERROR")
    void rejectMalformedSha256() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        String[] badDigests = {
            "not-a-valid-base64-sha256",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==",
            ""
        };

        for (String digest : badDigests) {
            mvc.perform(post("/v1/media/uploads")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", "badsha-" + UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "visitId": "%s",
                                      "fileName": "badsha.jpg",
                                      "contentType": "image/jpeg",
                                      "sizeBytes": 1024,
                                      "sha256": "%s"
                                    }
                                    """.formatted(visitId, digest)))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.error.details[*].field").value(hasItem("sha256")));
        }

        verify(storageAdapter, never()).generatePresignedPutUrl(any(), any(), any(), any(Duration.class));
    }

    @Test
    @DisplayName("Wrong Key / Metadata: S3 checksum, missing-checksum, contentType, and size mismatches return 400 UPLOAD_METADATA_MISMATCH")
    void rejectStorageMetadataTamperingOnComplete() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);
        String uploadId = createSession(token, visitId, 4096L);

        HeadObjectResponse[] tamperedObjects = {
            // 1. Different SHA-256 checksum
            HeadObjectResponse.builder().contentLength(4096L).contentType("image/jpeg").checksumSHA256(TAMPERED_SHA256).build(),
            // 2. Client bypassed checksum header (null checksum in S3 metadata)
            HeadObjectResponse.builder().contentLength(4096L).contentType("image/jpeg").checksumSHA256(null).build(),
            // 3. MIME swap (uploaded text/html or image/png instead of declared image/jpeg)
            HeadObjectResponse.builder().contentLength(4096L).contentType("text/html").checksumSHA256(VALID_SHA256).build(),
            // 4. Size mismatch (uploaded different byte length)
            HeadObjectResponse.builder().contentLength(8192L).contentType("image/jpeg").checksumSHA256(VALID_SHA256).build()
        };

        for (HeadObjectResponse head : tamperedObjects) {
            when(storageAdapter.headObject(any())).thenReturn(Optional.of(head));

            mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", "mismatch-" + UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("UPLOAD_METADATA_MISMATCH"));
        }

        UUID createdPhotoId = jdbc.queryForObject(
                "SELECT photo_id FROM upload_sessions WHERE id = ?", UUID.class, UUID.fromString(uploadId));
        assertThat(createdPhotoId).isNull();

        // 5. Oversized binary detected via S3 headObject (> 25 MiB) returns 413 TOO_LARGE
        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength(MAX_UPLOAD_BYTES + 1)
                .contentType("image/jpeg")
                .checksumSHA256(VALID_SHA256)
                .build()));
        mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "oversize-head-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error.code").value("TOO_LARGE"));
    }

    @Test
    @DisplayName("Wrong Key / Path: Non-UUID uploadId and photoId return 404 NOT_FOUND without leaking stack traces")
    void rejectMalformedUuidPathParameters() throws Exception {
        String token = newUserToken();

        mvc.perform(post("/v1/media/uploads/not-a-uuid/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "badpath-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));

        mvc.perform(get("/v1/photos/not-a-uuid")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
    }

    // =========================================================================
    // 4. OWNERSHIP, AUTHENTICATION, ADMIN ISOLATION & DTO SAFETY (BOLA / IDOR)
    // =========================================================================

    @Test
    @DisplayName("Ownership: Unauthenticated and forged alg=none JWT requests return 401 UNAUTHENTICATED")
    void rejectUnauthenticatedAndForgedJwtAccess() throws Exception {
        mvc.perform(post("/v1/media/uploads")
                        .header("Idempotency-Key", "unauth-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.error.requestId").isNotEmpty());

        mvc.perform(post("/v1/media/uploads/" + UUID.randomUUID() + "/complete")
                        .header("Idempotency-Key", "unauth-comp-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        mvc.perform(get("/v1/photos/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        // Unsigned alg=none JWT must be rejected
        mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer eyJhbGciOiJub25lIn0.eyJzdWIiOiJ4In0.")
                        .header("Idempotency-Key", "alg-none-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
    }

    @Test
    @DisplayName("Ownership (BOLA & Zero-Trust): Cross-user and ADMIN access return 404; mass-assignment and internal keys blocked")
    void enforceStrictOwnershipAdminIsolationAndDtoSafety() throws Exception {
        String tokenOwner = newUserToken();
        UUID ownerId = subjectOf(tokenOwner);
        String tokenAttacker = newUserToken();
        String tokenAdmin = newAdminToken();
        String ownerVisitId = startVisit(tokenOwner);

        // 1. Neither another USER nor an ADMIN can initiate upload into Owner's visit (404 NOT_FOUND)
        for (String intruderToken : new String[] {tokenAttacker, tokenAdmin}) {
            mvc.perform(post("/v1/media/uploads")
                            .header("Authorization", "Bearer " + intruderToken)
                            .header("Idempotency-Key", "bola-create-" + UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "visitId": "%s",
                                      "fileName": "intruder.jpg",
                                      "contentType": "image/jpeg",
                                      "sizeBytes": 4096,
                                      "sha256": "%s"
                                    }
                                    """.formatted(ownerVisitId, VALID_SHA256)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
        }

        // 2. Mass-assignment defense: Owner sends protected fields (userId, objectKey, status, photoId) -> ignored safely
        UUID spoofedUserId = UUID.randomUUID();
        UUID spoofedPhotoId = UUID.randomUUID();
        String createResp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + tokenOwner)
                        .header("Idempotency-Key", "mass-assign-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "visitId": "%s",
                                  "fileName": "owner.jpg",
                                  "contentType": "image/jpeg",
                                  "sizeBytes": 4096,
                                  "sha256": "%s",
                                  "userId": "%s",
                                  "objectKey": "evil/overwrite.jpg",
                                  "status": "COMPLETED",
                                  "photoId": "%s"
                                }
                                """.formatted(ownerVisitId, VALID_SHA256, spoofedUserId, spoofedPhotoId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String ownerUploadId = json.readTree(createResp).at("/data/uploadId").asText();

        var sessionRow = jdbc.queryForMap(
                "SELECT user_id, object_key, status, photo_id FROM upload_sessions WHERE id = ?",
                UUID.fromString(ownerUploadId));
        assertThat(sessionRow.get("user_id")).isEqualTo(ownerId);
        assertThat((String) sessionRow.get("object_key"))
                .startsWith("photos/" + ownerId + "/")
                .doesNotContain("evil/overwrite.jpg");
        assertThat(sessionRow.get("status")).isEqualTo("PENDING");
        assertThat(sessionRow.get("photo_id")).isNull();

        // 3. Neither another USER nor an ADMIN can complete Owner's upload session (404 NOT_FOUND)
        for (String intruderToken : new String[] {tokenAttacker, tokenAdmin}) {
            mvc.perform(post("/v1/media/uploads/" + ownerUploadId + "/complete")
                            .header("Authorization", "Bearer " + intruderToken)
                            .header("Idempotency-Key", "bola-comp-" + UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
        }

        // 4. Owner completes upload; response DTO must not expose internal S3 URIs or object keys
        String completeResp = mvc.perform(post("/v1/media/uploads/" + ownerUploadId + "/complete")
                        .header("Authorization", "Bearer " + tokenOwner)
                        .header("Idempotency-Key", "owner-comp-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        assertThat(completeResp)
                .doesNotContain("s3://")
                .doesNotContain("originalAssetUrl")
                .doesNotContain("original_asset_url")
                .doesNotContain("objectKey");

        String ownerPhotoId = json.readTree(completeResp).at("/data/id").asText();

        // 5. Neither another USER nor an ADMIN can read Owner's photo (404 NOT_FOUND)
        for (String intruderToken : new String[] {tokenAttacker, tokenAdmin}) {
            mvc.perform(get("/v1/photos/" + ownerPhotoId)
                            .header("Authorization", "Bearer " + intruderToken))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
        }

        // 6. Owner can read own photo, and DTO never leaks internal S3 asset URI or object key
        String getPhotoResp = mvc.perform(get("/v1/photos/" + ownerPhotoId)
                        .header("Authorization", "Bearer " + tokenOwner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(ownerPhotoId))
                .andReturn().getResponse().getContentAsString();
        assertThat(getPhotoResp)
                .doesNotContain("s3://")
                .doesNotContain("originalAssetUrl")
                .doesNotContain("original_asset_url")
                .doesNotContain("objectKey");
        verify(storageAdapter, never()).deleteObject(any());
    }

    private static byte[] createSampleJpegBytes(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(45, 110, 175));
            g.fillRect(0, 0, width, height);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, "jpeg", out)).isTrue();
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

    private JsonNode awaitReadyPhotoStatus(String token, String photoId, Duration timeout) throws Exception {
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

    private static void assertExifAndSensitiveStringsStripped(byte[] jpegBytes) throws Exception {
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpegBytes));
        assertThat(metadata.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
        assertThat(metadata.getDirectoriesOfType(ExifIFD0Directory.class)).isEmpty();
        assertThat(metadata.getDirectoriesOfType(ExifSubIFDDirectory.class)).isEmpty();
        assertThat(metadata.getDirectoriesOfType(XmpDirectory.class)).isEmpty();
        assertThat(metadata.getDirectoriesOfType(IptcDirectory.class)).isEmpty();

        String rawAscii = new String(jpegBytes, StandardCharsets.ISO_8859_1);
        assertThat(rawAscii)
                .doesNotContain("Apple")
                .doesNotContain("iPhone 15 Pro")
                .doesNotContain("SECRET-SERIAL-999")
                .doesNotContain("Exif\0\0");
    }

    private static byte[] createJpegWithSensitiveExif(int width, int height, int orientation) throws IOException {
        byte[] rawJpeg = createSampleJpegBytes(width, height);

        byte[] make = "Apple\0".getBytes(StandardCharsets.US_ASCII);
        byte[] model = "iPhone 15 Pro\0".getBytes(StandardCharsets.US_ASCII);
        byte[] serial = "SECRET-SERIAL-999\0".getBytes(StandardCharsets.US_ASCII);

        int ifd0Offset = 8;
        int exifSubIfdOffset = ifd0Offset + (2 + 5 * 12 + 4);
        int gpsIfdOffset = exifSubIfdOffset + (2 + 12 + 4);
        int makeOffset = gpsIfdOffset + (2 + 4 * 12 + 4);
        int modelOffset = makeOffset + make.length;
        int serialOffset = modelOffset + model.length;
        int gpsLatOffset = serialOffset + serial.length;
        int gpsLonOffset = gpsLatOffset + 24;

        ByteBuffer tiff = ByteBuffer.allocate(gpsLonOffset + 24).order(ByteOrder.BIG_ENDIAN);
        tiff.put((byte) 'M').put((byte) 'M').putShort((short) 42).putInt(ifd0Offset);
        tiff.putShort((short) 5);
        putIfdEntry(tiff, 0x010F, 2, make.length, makeOffset);
        putIfdEntry(tiff, 0x0110, 2, model.length, modelOffset);
        putIfdEntry(tiff, 0x0112, 3, 1, (orientation & 0xFFFF) << 16);
        putIfdEntry(tiff, 0x8769, 4, 1, exifSubIfdOffset);
        putIfdEntry(tiff, 0x8825, 4, 1, gpsIfdOffset);
        tiff.putInt(0);

        tiff.putShort((short) 1);
        putIfdEntry(tiff, 0xA431, 2, serial.length, serialOffset);
        tiff.putInt(0);

        tiff.putShort((short) 4);
        putIfdEntry(tiff, 0x0001, 2, 2, ('N' << 24));
        putIfdEntry(tiff, 0x0002, 5, 3, gpsLatOffset);
        putIfdEntry(tiff, 0x0003, 2, 2, ('E' << 24));
        putIfdEntry(tiff, 0x0004, 5, 3, gpsLonOffset);
        tiff.putInt(0);

        tiff.put(make).put(model).put(serial);
        tiff.putInt(21).putInt(1).putInt(1).putInt(1).putInt(4260).putInt(100);
        tiff.putInt(105).putInt(1).putInt(50).putInt(1).putInt(790).putInt(100);

        byte[] tiffBytes = tiff.array();
        byte[] exifHeader = {'E', 'x', 'i', 'f', 0x00, 0x00};
        ByteBuffer app1 = ByteBuffer.allocate(4 + exifHeader.length + tiffBytes.length).order(ByteOrder.BIG_ENDIAN);
        app1.put((byte) 0xFF).put((byte) 0xE1)
                .putShort((short) (2 + exifHeader.length + tiffBytes.length))
                .put(exifHeader)
                .put(tiffBytes);

        ByteArrayOutputStream combined = new ByteArrayOutputStream(rawJpeg.length + app1.capacity());
        combined.write(rawJpeg, 0, 2);
        combined.write(app1.array());
        combined.write(rawJpeg, 2, rawJpeg.length - 2);
        return combined.toByteArray();
    }

    private static void putIfdEntry(ByteBuffer buf, int tag, int type, int count, int val) {
        buf.putShort((short) tag).putShort((short) type).putInt(count).putInt(val);
    }
}
