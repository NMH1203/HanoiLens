package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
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
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;

/**
 * End-to-end integration tests for asynchronous thumbnail/preview generation,
 * EXIF orientation normalization, and GPS/device EXIF stripping (Task T24).
 */
class PhotoProcessingIntegrationTest extends IntegrationTestBase {

    private static final String SHA256_BASE64 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @MockBean S3StorageAdapter storageAdapter;

    private UUID destinationId;
    private Map<String, byte[]> uploadedDerivedObjects;

    @BeforeEach
    void setUp() {
        uploadedDerivedObjects = new ConcurrentHashMap<>();
        destinationId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, 'Hoàng Thành Thăng Long', 'Ba Đình', 'CIRCLE', 21.0352, 105.8403, 250, 'PUBLISHED',
                        'Imperial Citadel of Thang Long.', 'CENTRAL', true)
                """, destinationId, "httl-" + destinationId);

        when(storageAdapter.generatePresignedPutUrl(any(), any(), any(), any(Duration.class)))
                .thenReturn("http://localhost:9000/presigned-put-url");
        when(storageAdapter.getStorageUri(any()))
                .thenAnswer(inv -> "s3://hanoilens-media/" + inv.getArgument(0));
        when(storageAdapter.toPresignedGetUrl(any(), any(Duration.class)))
                .thenAnswer(inv -> {
                    String uri = inv.getArgument(0);
                    String suffix = uri.endsWith("thumb.jpg") ? "thumb" : "preview";
                    return "http://localhost:9000/signed-get/" + suffix + "?X-Amz-Signature=mock";
                });
        doAnswer(inv -> {
            String key = inv.getArgument(0);
            byte[] data = inv.getArgument(1);
            uploadedDerivedObjects.put(key, data);
            return null;
        }).when(storageAdapter).putObjectBytes(any(), any(), any());
    }

    @Test
    @DisplayName("T24 Async Flow: Valid EXIF/GPS JPEG transitions PROCESSING -> READY with rotated, EXIF-free derived assets")
    void validExifGpsJpeg_processesAsynchronouslyToReadyWithStrippedVariants() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        byte[] jpegWithExif = createJpegWithOrientation6AndGps(1600, 1000);
        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength((long) jpegWithExif.length)
                .contentType("image/jpeg")
                .checksumSHA256(SHA256_BASE64)
                .build()));
        when(storageAdapter.getObjectBytes(any(), anyLong())).thenReturn(Optional.of(jpegWithExif));

        String photoId = createAndCompleteUpload(token, visitId, "camera_gps.jpg", "image/jpeg", jpegWithExif.length);

        JsonNode finalPhoto = awaitTerminalPhotoStatus(token, photoId, Duration.ofSeconds(10));
        assertThat(finalPhoto.get("status").asText()).isEqualTo("READY");
        assertThat(finalPhoto.get("processedAt").asText()).isNotBlank();
        // API must return short-lived HTTP(S) signed read URLs, never raw internal s3:// URIs
        assertThat(finalPhoto.get("thumbnailAssetUrl").asText())
                .startsWith("http://")
                .doesNotStartWith("s3://")
                .contains("X-Amz-Signature=");
        assertThat(finalPhoto.get("previewAssetUrl").asText())
                .startsWith("http://")
                .doesNotStartWith("s3://")
                .contains("X-Amz-Signature=");
        assertThat(finalPhoto.has("errorCode")).isFalse();

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT original_asset_url, thumbnail_asset_url, preview_asset_url, processing_status, processed_at "
                        + "FROM photos WHERE id = ?",
                UUID.fromString(photoId));
        assertThat(row.get("processing_status")).isEqualTo("READY");
        assertThat(row.get("processed_at")).isNotNull();
        assertThat(row.get("thumbnail_asset_url")).isNotEqualTo(row.get("original_asset_url"));
        assertThat(row.get("preview_asset_url")).isNotEqualTo(row.get("original_asset_url"));

        // Verify both derived uploads were written under separate keys and stripped of GPS/EXIF
        assertThat(uploadedDerivedObjects).hasSize(2);
        byte[] thumbBytes = uploadedDerivedObjects.entrySet().stream()
                .filter(e -> e.getKey().endsWith("/thumb.jpg"))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElseThrow();
        byte[] previewBytes = uploadedDerivedObjects.entrySet().stream()
                .filter(e -> e.getKey().endsWith("/preview.jpg"))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElseThrow();

        BufferedImage thumb = ImageIO.read(new ByteArrayInputStream(thumbBytes));
        BufferedImage preview = ImageIO.read(new ByteArrayInputStream(previewBytes));
        // Input 1600x1000 landscape with Orientation 6 -> portrait (height > width)
        assertThat(thumb.getHeight()).isEqualTo(400);
        assertThat(thumb.getWidth()).isEqualTo(250);
        assertThat(preview.getHeight()).isEqualTo(1280);
        assertThat(preview.getWidth()).isEqualTo(800);

        assertNoExifOrGps(thumbBytes);
        assertNoExifOrGps(previewBytes);
    }

    @Test
    @DisplayName("T24 Async Flow: Malicious disguised script fails validation and never triggers derived uploads")
    void maliciousFile_transitionsToFailedAndNeverUploadsDerivedAssets() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        byte[] malicious = "#!/bin/sh\necho bad\n".getBytes(StandardCharsets.UTF_8);
        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength((long) malicious.length)
                .contentType("image/jpeg")
                .checksumSHA256(SHA256_BASE64)
                .build()));
        when(storageAdapter.getObjectBytes(any(), anyLong())).thenReturn(Optional.of(malicious));

        String photoId = createAndCompleteUpload(token, visitId, "bad.jpg", "image/jpeg", malicious.length);

        JsonNode finalPhoto = awaitTerminalPhotoStatus(token, photoId, Duration.ofSeconds(5));
        assertThat(finalPhoto.get("status").asText()).isEqualTo("FAILED");
        assertThat(finalPhoto.get("errorCode").asText()).isEqualTo("UNSUPPORTED_MEDIA_TYPE");
        assertThat(finalPhoto.has("thumbnailAssetUrl")).isFalse();
        assertThat(finalPhoto.has("previewAssetUrl")).isFalse();

        verify(storageAdapter, never()).putObjectBytes(any(), any(), any());
        assertThat(uploadedDerivedObjects).isEmpty();
    }

    @Test
    @DisplayName("T24 Async Flow: Preview upload failure cleans up uploaded thumb.jpg and marks photo FAILED (PROCESSING_FAILED)")
    void asyncStorageWriteFailure_cleansUpPartialThumbAndMarksFailedWithProcessingFailed() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token);

        byte[] validJpeg = createJpegWithOrientation6AndGps(200, 120);
        when(storageAdapter.headObject(any())).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength((long) validJpeg.length)
                .contentType("image/jpeg")
                .checksumSHA256(SHA256_BASE64)
                .build()));
        when(storageAdapter.getObjectBytes(any(), anyLong())).thenReturn(Optional.of(validJpeg));
        // Allow thumb.jpg upload to succeed, then fail on preview.jpg to verify partial cleanup
        doAnswer(inv -> {
            String key = inv.getArgument(0);
            if (key.endsWith("/preview.jpg")) {
                throw new RuntimeException("Simulated S3 preview write outage");
            }
            uploadedDerivedObjects.put(key, inv.getArgument(1));
            return null;
        }).when(storageAdapter).putObjectBytes(any(), any(), any());

        String photoId = createAndCompleteUpload(token, visitId, "outage.jpg", "image/jpeg", validJpeg.length);

        JsonNode finalPhoto = awaitTerminalPhotoStatus(token, photoId, Duration.ofSeconds(10));
        assertThat(finalPhoto.get("status").asText()).isEqualTo("FAILED");
        assertThat(finalPhoto.get("errorCode").asText()).isEqualTo("PROCESSING_FAILED");
        assertThat(finalPhoto.get("processedAt").asText()).isNotBlank();

        verify(storageAdapter).deleteObject(org.mockito.ArgumentMatchers.endsWith("/derived/" + photoId + "/thumb.jpg"));
    }

    private JsonNode awaitTerminalPhotoStatus(String token, String photoId, Duration timeout) throws Exception {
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

    private String newUserToken() throws Exception {
        String email = "proc-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/v1/auth/register").with(freshClient()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"displayName\":\"ProcTester\",\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isCreated());
        String body = mvc.perform(post("/v1/auth/login").with(freshClient()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).at("/data/accessToken").asText();
    }

    private String startVisit(String token) throws Exception {
        String body = mvc.perform(post("/v1/destinations/" + destinationId + "/arrival-checks")
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"position\":{\"latitude\":21.0352,\"longitude\":105.8403},"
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
                .andExpect(jsonPath("$.data.status").value("PROCESSING"))
                .andReturn().getResponse().getContentAsString();

        return json.readTree(completeResp).at("/data/id").asText();
    }

    private static void assertNoExifOrGps(byte[] jpegBytes) throws Exception {
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpegBytes));
        assertThat(metadata.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
        assertThat(metadata.getDirectoriesOfType(ExifIFD0Directory.class)).isEmpty();
        assertThat(metadata.getDirectoriesOfType(ExifSubIFDDirectory.class)).isEmpty();
    }

    private static byte[] createJpegWithOrientation6AndGps(int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(new Color(40, 120, 180));
            g.fillRect(0, 0, width, height);
            g.setColor(new Color(230, 50, 40));
            g.fillRect(0, 0, width / 2, height / 2);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream jpegOut = new ByteArrayOutputStream();
        assertThat(ImageIO.write(img, "jpeg", jpegOut)).isTrue();
        byte[] rawJpeg = jpegOut.toByteArray();

        byte[] make = "TestPhone\0".getBytes(StandardCharsets.US_ASCII);
        byte[] model = "Pixel\0".getBytes(StandardCharsets.US_ASCII);
        byte[] serial = "SN123456\0".getBytes(StandardCharsets.US_ASCII);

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
        putIfd(tiff, 0x010F, 2, make.length, makeOffset);
        putIfd(tiff, 0x0110, 2, model.length, modelOffset);
        putIfd(tiff, 0x0112, 3, 1, 6 << 16);
        putIfd(tiff, 0x8769, 4, 1, exifSubIfdOffset);
        putIfd(tiff, 0x8825, 4, 1, gpsIfdOffset);
        tiff.putInt(0);

        tiff.putShort((short) 1);
        putIfd(tiff, 0xA431, 2, serial.length, serialOffset);
        tiff.putInt(0);

        tiff.putShort((short) 4);
        putIfd(tiff, 0x0001, 2, 2, ('N' << 24));
        putIfd(tiff, 0x0002, 5, 3, gpsLatOffset);
        putIfd(tiff, 0x0003, 2, 2, ('E' << 24));
        putIfd(tiff, 0x0004, 5, 3, gpsLonOffset);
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

    private static void putIfd(ByteBuffer buf, int tag, int type, int count, int val) {
        buf.putShort((short) tag).putShort((short) type).putInt(count).putInt(val);
    }
}
