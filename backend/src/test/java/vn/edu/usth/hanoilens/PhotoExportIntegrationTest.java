package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.service.PhotoExportRecoveryService;
import vn.edu.usth.hanoilens.modules.media.service.PhotoExportStateService;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * End-to-end integration tests for Task T40 (Journey Stamp Watermark Export, EXIF Stripping,
 * LocationPrecision Anti-Escalation, Source Variant Ownership &amp; S3 Delete Cleanup).
 */
class PhotoExportIntegrationTest extends IntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PhotoExportRecoveryService photoExportRecoveryService;
    @Autowired PhotoExportStateService photoExportStateService;

    @SpyBean S3StorageAdapter storageAdapter;

    private final Map<String, byte[]> inMemoryBucket = new ConcurrentHashMap<>();
    private UUID destinationId;
    private String destinationName;
    private UUID landmarkId;

    @BeforeEach
    void setUp() {
        inMemoryBucket.clear();

        doAnswer(inv -> Optional.ofNullable(inMemoryBucket.get(inv.getArgument(0, String.class))))
                .when(storageAdapter).getObjectBytes(anyString(), anyLong());
        doAnswer(inv -> {
            String key = inv.getArgument(0, String.class);
            byte[] data = inv.getArgument(1, byte[].class);
            inMemoryBucket.put(key, data.clone());
            return null;
        }).when(storageAdapter).putObjectBytes(anyString(), any(byte[].class), anyString());
        doAnswer(inv -> {
            inMemoryBucket.remove(inv.getArgument(0, String.class));
            return null;
        }).when(storageAdapter).deleteObject(anyString());

        destinationId = Ids.newId();
        destinationName = "Export test heritage " + destinationId;
        landmarkId = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, is_featured)
                VALUES (?, ?, ?, 'Đống Đa', 'CIRCLE', 21.028511, 105.835536, 250, 'PUBLISHED',
                        'Export test site.', true)
                """, destinationId, "exp-t40-" + destinationId, destinationName);
        jdbc.update("""
                INSERT INTO landmarks (id, destination_id, name, description, is_checkpoint, location_geom)
                VALUES (?, ?, 'Khuê Văn Các', 'Pavilion of Literature.', true,
                        ST_SetSRID(ST_MakePoint(105.835744, 21.028812), 4326))
                """, landmarkId, destinationId);
    }

    @AfterEach
    void tearDown() {
        reset(storageAdapter);
        inMemoryBucket.clear();
    }

    @Test
    @DisplayName("T40: Export from EXIF-bearing original strips 100% GPS/device EXIF, keeps original immutable, returns signed GET URL, and cleans S3 on photo delete")
    void createPhotoExport_stripsExifGpsAndDeviceMetadataAndCleansUpOnPhotoDelete() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId, "DESTINATION");

        byte[] originalJpeg = createJpegWithExifGps(400, 300, 6);
        String originalSha = sha256Hex(originalJpeg);
        UUID photoId = insertPhotoWithS3Original(
                owner.userId(), visitId, destinationId, landmarkId, "DESTINATION", "READY", originalJpeg);
        String originalKey = "photos/" + owner.userId() + "/2026/12/orig-" + photoId + ".jpg";

        String exportResp = mvc.perform(post("/v1/photos/" + photoId + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "exp-exif-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "style": "POSTCARD",
                                  "fields": ["DESTINATION", "DISTRICT", "CAPTURED_AT", "WEATHER"],
                                  "locationPrecision": "DESTINATION",
                                  "format": "JPEG",
                                  "quality": 88
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.statusUrl").isNotEmpty())
                .andExpect(jsonPath("$.data.downloadUrl").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String exportId = json.readTree(exportResp).at("/data/id").asText();

        JsonNode readyExport = pollExportUntilTerminal(owner.token(), exportId);
        assertThat(readyExport.get("status").asText()).isEqualTo("READY");
        assertThat(readyExport.get("statusUrl").asText()).isEqualTo("/v1/exports/" + exportId);
        String downloadUrl = readyExport.get("downloadUrl").asText();
        assertThat(downloadUrl).startsWith("http").contains("X-Amz-Signature=").doesNotContain("s3://");
        assertThat(Instant.parse(readyExport.get("expiresAt").asText())).isAfter(Instant.now());

        // Original object on S3 must remain byte-for-byte immutable
        assertThat(sha256Hex(inMemoryBucket.get(originalKey))).isEqualTo(originalSha);

        // Exported object exists under its claim-scoped export key and has ZERO EXIF/GPS tags
        String storedExportUri = jdbc.queryForObject(
                "SELECT exported_asset_url FROM photo_exports WHERE id = ?", String.class, UUID.fromString(exportId));
        assertThat(storedExportUri).isNotBlank();
        String exportKey = storageAdapter.extractObjectKey(storedExportUri).orElseThrow();
        assertThat(exportKey).startsWith("photos/" + owner.userId() + "/exports/" + exportId + "-");
        assertThat(inMemoryBucket).containsKey(exportKey);
        byte[] exportedBytes = inMemoryBucket.get(exportKey);

        Metadata exportedMeta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(exportedBytes));
        assertThat(exportedMeta.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
        assertThat(exportedMeta.getDirectoriesOfType(ExifIFD0Directory.class)).isEmpty();
        assertThat(exportedMeta.getDirectoriesOfType(ExifSubIFDDirectory.class)).isEmpty();

        // POSTCARD frame expands dimensions beyond upright 300x400
        BufferedImage rendered = ImageIO.read(new ByteArrayInputStream(exportedBytes));
        assertThat(rendered).isNotNull();
        assertThat(rendered.getWidth()).isGreaterThan(300);
        assertThat(rendered.getHeight()).isGreaterThan(400);

        // DELETE /v1/photos/{id} cascades photo_exports row and deletes exported S3 object
        mvc.perform(delete("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNoContent());

        Integer remainingExports = jdbc.queryForObject(
                "SELECT COUNT(*) FROM photo_exports WHERE id = ?", Integer.class, UUID.fromString(exportId));
        assertThat(remainingExports).isZero();

        long deadline = System.currentTimeMillis() + 5_000L;
        while (System.currentTimeMillis() < deadline && inMemoryBucket.containsKey(exportKey)) {
            Thread.sleep(50);
        }
        assertThat(inMemoryBucket).doesNotContainKey(exportKey);
    }

    @Test
    @DisplayName("T40: LocationPrecision escalation returns 422 PRECISION_ESCALATION and location_display never exceeds permitted level")
    void createPhotoExport_enforcesLocationPrecisionAndDisplayProjection() throws Exception {
        UserSession owner = registerAndLogin();

        // 1) Photo with NONE precision -> any higher precision rejected with 422 PRECISION_ESCALATION
        UUID visitNone = insertActiveVisit(owner.userId(), destinationId, "EXACT");
        UUID photoNone = insertPhotoWithS3Original(
                owner.userId(), visitNone, destinationId, landmarkId, "NONE", "READY", createJpegWithExifGps(320, 240, 1));

        for (String escalated : new String[] {"DISTRICT", "DESTINATION", "APPROXIMATE", "EXACT"}) {
            mvc.perform(post("/v1/photos/" + photoNone + "/exports")
                            .header("Authorization", "Bearer " + owner.token())
                            .header("Idempotency-Key", "exp-esc-none-" + escalated + "-" + UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "style": "POSTCARD",
                                      "fields": ["DESTINATION", "DISTRICT"],
                                      "locationPrecision": "%s",
                                      "format": "JPEG"
                                    }
                                    """.formatted(escalated)))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("PRECISION_ESCALATION"));
        }

        // Valid NONE export stores empty location_display and null weather_text (never prints city/place/coords)
        String noneResp = mvc.perform(post("/v1/photos/" + photoNone + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "exp-ok-none-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "style": "MINIMALIST",
                                  "fields": ["DESTINATION", "DISTRICT", "CAPTURED_AT", "WEATHER"],
                                  "locationPrecision": "NONE",
                                  "format": "JPEG"
                                }
                                """))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID noneExportId = UUID.fromString(json.readTree(noneResp).at("/data/id").asText());
        assertThat(jdbc.queryForObject("SELECT location_display FROM photo_exports WHERE id = ?", String.class, noneExportId))
                .isEmpty();
        assertThat(jdbc.queryForObject("SELECT weather_text FROM photo_exports WHERE id = ?", String.class, noneExportId))
                .isNull();

        // 2) Photo with DESTINATION precision -> EXACT rejected (422), DISTRICT capped at district only
        UUID photoDest = insertPhotoWithS3Original(
                owner.userId(), visitNone, destinationId, landmarkId, "DESTINATION", "READY", createJpegWithExifGps(320, 240, 1));

        mvc.perform(post("/v1/photos/" + photoDest + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "exp-esc-dest-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "style": "MAP_STAMP",
                                  "fields": ["DESTINATION", "DISTRICT"],
                                  "locationPrecision": "EXACT",
                                  "format": "JPEG"
                                }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("PRECISION_ESCALATION"));

        String distResp = mvc.perform(post("/v1/photos/" + photoDest + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "exp-ok-dist-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "style": "POSTCARD",
                                  "fields": ["DESTINATION", "DISTRICT"],
                                  "locationPrecision": "DISTRICT",
                                  "format": "JPEG"
                                }
                                """))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID distExportId = UUID.fromString(json.readTree(distResp).at("/data/id").asText());
        assertThat(jdbc.queryForObject("SELECT location_display FROM photo_exports WHERE id = ?", String.class, distExportId))
                .isEqualTo("Đống Đa, Hà Nội")
                .doesNotContain(destinationName)
                .doesNotContain("21.");

        // 3) Photo with EXACT precision -> APPROXIMATE rounds to 2 decimals, EXACT uses public landmark coordinates
        UUID photoExact = insertPhotoWithS3Original(
                owner.userId(), visitNone, destinationId, landmarkId, "EXACT", "READY", createJpegWithExifGps(320, 240, 1));

        String approxResp = mvc.perform(post("/v1/photos/" + photoExact + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "exp-ok-approx-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "style": "MAP_STAMP",
                                  "fields": ["DESTINATION"],
                                  "locationPrecision": "APPROXIMATE",
                                  "format": "JPEG"
                                }
                                """))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID approxExportId = UUID.fromString(json.readTree(approxResp).at("/data/id").asText());
        assertThat(jdbc.queryForObject("SELECT location_display FROM photo_exports WHERE id = ?", String.class, approxExportId))
                .contains("21.03°N, 105.84°E")
                .doesNotContain("21.0288");

        String exactResp = mvc.perform(post("/v1/photos/" + photoExact + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "exp-ok-exact-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "style": "MAP_STAMP",
                                  "fields": ["DESTINATION"],
                                  "locationPrecision": "EXACT",
                                  "format": "JPEG"
                                }
                                """))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID exactExportId = UUID.fromString(json.readTree(exactResp).at("/data/id").asText());
        assertThat(jdbc.queryForObject("SELECT location_display FROM photo_exports WHERE id = ?", String.class, exactExportId))
                .contains("21.0288°N, 105.8357°E");
    }

    @Test
    @DisplayName("T40: Export from READY EDIT variant succeeds; PENDING/mismatched/foreign variants rejected; idempotency and recovery work")
    void sourceVariantGuardsIdempotencyAndRecovery() throws Exception {
        UserSession owner = registerAndLogin();
        UserSession otherUser = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId, "DESTINATION");
        UUID photo1 = insertPhotoWithS3Original(
                owner.userId(), visitId, destinationId, null, "DESTINATION", "READY", createJpegWithExifGps(320, 240, 1));
        UUID photo2 = insertPhotoWithS3Original(
                owner.userId(), visitId, destinationId, null, "DESTINATION", "READY", createJpegWithExifGps(320, 240, 1));

        UUID otherVisit = insertActiveVisit(otherUser.userId(), destinationId, "DESTINATION");
        UUID otherPhoto = insertPhotoWithS3Original(
                otherUser.userId(), otherVisit, destinationId, null, "DESTINATION", "READY", createJpegWithExifGps(320, 240, 1));

        // Insert READY edit variant on photo1, PENDING edit variant on photo1, and READY variant on photo2 & otherPhoto
        UUID readyVariantId = insertEditVariant(photo1, owner.userId(), "READY", createJpegWithExifGps(200, 150, 1));
        UUID pendingVariantId = insertEditVariant(photo1, owner.userId(), "PENDING", null);
        UUID otherPhotoVariantId = insertEditVariant(photo2, owner.userId(), "READY", createJpegWithExifGps(200, 150, 1));
        UUID foreignVariantId = insertEditVariant(otherPhoto, otherUser.userId(), "READY", createJpegWithExifGps(200, 150, 1));

        // 1) Missing Idempotency-Key -> 400
        mvc.perform(post("/v1/photos/" + photo1 + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"style\":\"POSTCARD\",\"locationPrecision\":\"DESTINATION\",\"format\":\"JPEG\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REQUIRED"));

        // 2) PENDING sourceVariantId -> 409 INVALID_VARIANT_STATE
        mvc.perform(post("/v1/photos/" + photo1 + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "exp-pending-var-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceVariantId": "%s",
                                  "style": "FILM_BORDER",
                                  "locationPrecision": "DESTINATION",
                                  "format": "JPEG"
                                }
                                """.formatted(pendingVariantId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("INVALID_VARIANT_STATE"));

        // 3) Variant from another photo of same user -> 404
        mvc.perform(post("/v1/photos/" + photo1 + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "exp-wrong-photo-var-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceVariantId": "%s",
                                  "style": "FILM_BORDER",
                                  "locationPrecision": "DESTINATION",
                                  "format": "JPEG"
                                }
                                """.formatted(otherPhotoVariantId)))
                .andExpect(status().isNotFound());

        // 4) Variant owned by another user -> 404 (BOLA)
        mvc.perform(post("/v1/photos/" + photo1 + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "exp-foreign-var-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceVariantId": "%s",
                                  "style": "FILM_BORDER",
                                  "locationPrecision": "DESTINATION",
                                  "format": "JPEG"
                                }
                                """.formatted(foreignVariantId)))
                .andExpect(status().isNotFound());

        // 5) READY sourceVariantId -> 202 + idempotent replay returns identical 202 + renders READY
        String idemKey = "exp-var-ok-" + UUID.randomUUID();
        String body = """
                {
                  "sourceVariantId": "%s",
                  "style": "FILM_BORDER",
                  "fields": ["DESTINATION", "CAPTURED_AT"],
                  "locationPrecision": "DESTINATION",
                  "format": "JPEG",
                  "quality": 85
                }
                """.formatted(readyVariantId);
        String first = mvc.perform(post("/v1/photos/" + photo1 + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String replay = mvc.perform(post("/v1/photos/" + photo1 + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(replay)).isEqualTo(json.readTree(first));

        String exportId = json.readTree(first).at("/data/id").asText();
        JsonNode readyExport = pollExportUntilTerminal(owner.token(), exportId);
        assertThat(readyExport.get("status").asText()).isEqualTo("READY");

        // Verify the exported image was rendered from the 200x150 variant (not the 320x240 original)
        String varExportUri = jdbc.queryForObject(
                "SELECT exported_asset_url FROM photo_exports WHERE id = ?", String.class, UUID.fromString(exportId));
        BufferedImage varExportImg = ImageIO.read(new ByteArrayInputStream(
                inMemoryBucket.get(storageAdapter.extractObjectKey(varExportUri).orElseThrow())));
        assertThat(varExportImg.getWidth()).isLessThan(260);

        // Same key + different body -> 422 IDEMPOTENCY_KEY_REUSED
        mvc.perform(post("/v1/photos/" + photo1 + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"style\":\"MINIMALIST\",\"locationPrecision\":\"NONE\",\"format\":\"JPEG\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"));

        // 6) Missing source bytes on S3 transitions export from PENDING -> FAILED (OBJECT_NOT_FOUND)
        UUID missingBytesPhoto = insertPhotoWithS3Original(
                owner.userId(), visitId, destinationId, null, "DESTINATION", "READY", createJpegWithExifGps(200, 150, 1));
        inMemoryBucket.remove("photos/" + owner.userId() + "/2026/12/orig-" + missingBytesPhoto + ".jpg");
        String failResp = mvc.perform(post("/v1/photos/" + missingBytesPhoto + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "exp-missing-src-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"style\":\"POSTCARD\",\"locationPrecision\":\"NONE\",\"format\":\"JPEG\"}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String failedExportId = json.readTree(failResp).at("/data/id").asText();
        JsonNode failedNode = pollExportUntilTerminal(owner.token(), failedExportId);
        assertThat(failedNode.get("status").asText()).isEqualTo("FAILED");
        assertThat(failedNode.has("downloadUrl")).isFalse();
        assertThat(jdbc.queryForObject("SELECT error_code FROM photo_exports WHERE id = ?",
                String.class, UUID.fromString(failedExportId))).isEqualTo("OBJECT_NOT_FOUND");

        // 7) Non-READY source photo (PENDING / PROCESSING / FAILED) -> 409 INVALID_PHOTO_STATE
        UUID processingPhoto = insertPhotoWithS3Original(
                owner.userId(), visitId, destinationId, null, "DESTINATION", "PROCESSING", createJpegWithExifGps(200, 150, 1));
        mvc.perform(post("/v1/photos/" + processingPhoto + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "exp-not-ready-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"style\":\"POSTCARD\",\"locationPrecision\":\"NONE\",\"format\":\"JPEG\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("INVALID_PHOTO_STATE"));

        // 8) Interrupted PENDING/PROCESSING exports recover to READY and stale tokens are fenced
        UUID stuckExportId = Ids.newId();
        jdbc.update("""
                INSERT INTO photo_exports (id, photo_id, user_id, stamp_style, location_display, fields,
                                           location_precision, format, quality, status, requested_at)
                VALUES (?, ?, ?, 'HERITAGE_MONOGRAM', 'Văn Miếu - Quốc Tử Giám', '["DESTINATION"]'::jsonb,
                        'DESTINATION', 'JPEG', 90, 'PENDING', now() - interval '10 minutes')
                """, stuckExportId, photo1, owner.userId());

        int dispatched = photoExportRecoveryService.recoverInterruptedExports(Duration.ofMinutes(2));
        assertThat(dispatched).isGreaterThanOrEqualTo(1);
        assertThat(pollExportUntilTerminal(owner.token(), stuckExportId.toString()).get("status").asText())
                .isEqualTo("READY");

        UUID fencedExportId = Ids.newId();
        jdbc.update("""
                INSERT INTO photo_exports (id, photo_id, user_id, stamp_style, location_display, fields,
                                           location_precision, format, quality, status, requested_at)
                VALUES (?, ?, ?, 'POSTCARD', '', '[]'::jsonb, 'NONE', 'JPEG', 90, 'PENDING', now())
                """, fencedExportId, photo1, owner.userId());
        UUID oldToken = UUID.randomUUID();
        UUID newToken = UUID.randomUUID();
        assertThat(photoExportStateService.markProcessingIfPending(fencedExportId, oldToken)).isTrue();
        assertThat(photoExportStateService.reclaimProcessingToPending(fencedExportId, Instant.now().plusSeconds(1))).isTrue();
        assertThat(photoExportStateService.markProcessingIfPending(fencedExportId, newToken)).isTrue();
        assertThat(photoExportStateService.markReady(fencedExportId, oldToken, "s3://hanoilens-media/stale.jpg", Instant.now()))
                .isFalse();
        photoExportStateService.markFailed(fencedExportId, oldToken, "STALE_FAILURE");
        assertThat(jdbc.queryForObject("SELECT status FROM photo_exports WHERE id = ?", String.class, fencedExportId))
                .isEqualTo("PROCESSING");
        assertThat(photoExportStateService.markReady(fencedExportId, newToken, "s3://hanoilens-media/current.jpg", Instant.now()))
                .isTrue();
    }

    private JsonNode pollExportUntilTerminal(String token, String exportId) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000L;
        JsonNode latest = null;
        while (System.currentTimeMillis() < deadline) {
            String resp = mvc.perform(get("/v1/exports/" + exportId)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            latest = json.readTree(resp).at("/data");
            String status = latest.get("status").asText();
            if ("READY".equals(status) || "FAILED".equals(status)) {
                return latest;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Export did not reach READY/FAILED within timeout; last=" + latest);
    }

    private record UserSession(UUID userId, String token) {
    }

    private UserSession registerAndLogin() throws Exception {
        String email = "t40-" + UUID.randomUUID() + "@example.com";
        String reg = mvc.perform(post("/v1/auth/register").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Exporter\",\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID userId = UUID.fromString(json.readTree(reg).at("/data/id").asText());

        String login = mvc.perform(post("/v1/auth/login").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return new UserSession(userId, json.readTree(login).at("/data/accessToken").asText());
    }

    private UUID insertActiveVisit(UUID userId, UUID dstId, String precision) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at)
                VALUES (?, ?, ?, 'ACTIVE', ?, now() - interval '15 minutes')
                """, id, userId, dstId, precision);
        return id;
    }

    private UUID insertPhotoWithS3Original(
            UUID userId, UUID visitId, UUID dstId, UUID lmId, String precision, String status, byte[] originalBytes) {
        UUID id = Ids.newId();
        String originalKey = "photos/" + userId + "/2026/12/orig-" + id + ".jpg";
        inMemoryBucket.put(originalKey, originalBytes.clone());

        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, landmark_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, userId, visitId, dstId, lmId,
                "s3://hanoilens-media/" + originalKey,
                Timestamp.from(now), precision, status,
                "READY".equals(status) ? Timestamp.from(now) : null,
                "READY".equals(status) ? "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/thumb.jpg" : null,
                "READY".equals(status) ? "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/preview.jpg" : null);
        return id;
    }

    private UUID insertEditVariant(UUID photoId, UUID userId, String status, byte[] variantBytes) {
        UUID id = Ids.newId();
        String assetUri = null;
        Timestamp processedAt = null;
        if ("READY".equals(status) && variantBytes != null) {
            String key = "photos/" + userId + "/derived/" + photoId + "/edit-" + id + ".jpg";
            inMemoryBucket.put(key, variantBytes.clone());
            assetUri = "s3://hanoilens-media/" + key;
            processedAt = Timestamp.from(Instant.now());
        }
        jdbc.update("""
                INSERT INTO photo_variants (id, photo_id, user_id, kind, status, asset_url, edit_recipe, created_at, processed_at)
                VALUES (?, ?, ?, 'EDIT', ?, ?, '{}'::jsonb, now(), ?)
                """, id, photoId, userId, status, assetUri, processedAt);
        return id;
    }

    private static String sha256Hex(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(data));
    }

    private static byte[] createJpegWithExifGps(int width, int height, int orientation) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(new Color(45, 115, 175));
            g.fillRect(0, 0, width, height / 2);
            g.setColor(new Color(180, 90, 60));
            g.fillRect(0, height / 2, width, height - height / 2);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream jpegOut = new ByteArrayOutputStream();
        assertThat(ImageIO.write(img, "jpeg", jpegOut)).isTrue();
        byte[] rawJpeg = jpegOut.toByteArray();

        byte[] app1 = buildExifApp1Segment(orientation);
        ByteArrayOutputStream combined = new ByteArrayOutputStream(rawJpeg.length + app1.length);
        combined.write(rawJpeg, 0, 2);
        combined.write(app1);
        combined.write(rawJpeg, 2, rawJpeg.length - 2);
        return combined.toByteArray();
    }

    private static byte[] buildExifApp1Segment(int orientation) throws IOException {
        ByteArrayOutputStream tiff = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(tiff);

        out.writeByte('M');
        out.writeByte('M');
        out.writeShort(42);
        out.writeInt(8);

        int ifd0Start = 8;
        int ifd0Count = 5;
        int ifd0End = ifd0Start + 2 + ifd0Count * 12 + 4;

        byte[] makeBytes = "TestPhone\0".getBytes(StandardCharsets.US_ASCII);
        byte[] modelBytes = "Pixel\0".getBytes(StandardCharsets.US_ASCII);
        byte[] serialBytes = "SN123456\0".getBytes(StandardCharsets.US_ASCII);

        int makeOffset = ifd0End;
        int modelOffset = makeOffset + makeBytes.length;
        int exifIfdOffset = modelOffset + modelBytes.length;
        int exifIfdSize = 2 + 12 + 4;
        int serialOffset = exifIfdOffset + exifIfdSize;
        int gpsIfdOffset = serialOffset + serialBytes.length;
        int gpsIfdSize = 2 + 4 * 12 + 4;
        int latRatOffset = gpsIfdOffset + gpsIfdSize;
        int lonRatOffset = latRatOffset + 24;

        out.writeShort(ifd0Count);
        writeIfdEntry(out, 0x010F, 2, makeBytes.length, makeOffset);
        writeIfdEntry(out, 0x0110, 2, modelBytes.length, modelOffset);
        writeIfdEntry(out, 0x0112, 3, 1, orientation << 16);
        writeIfdEntry(out, 0x8769, 4, 1, exifIfdOffset);
        writeIfdEntry(out, 0x8825, 4, 1, gpsIfdOffset);
        out.writeInt(0);

        out.write(makeBytes);
        out.write(modelBytes);

        out.writeShort(1);
        writeIfdEntry(out, 0xA431, 2, serialBytes.length, serialOffset);
        out.writeInt(0);
        out.write(serialBytes);

        out.writeShort(4);
        writeIfdEntry(out, 0x0001, 2, 2, ('N' << 24));
        writeIfdEntry(out, 0x0002, 5, 3, latRatOffset);
        writeIfdEntry(out, 0x0003, 2, 2, ('E' << 24));
        writeIfdEntry(out, 0x0004, 5, 3, lonRatOffset);
        out.writeInt(0);

        writeRational(out, 21, 1);
        writeRational(out, 1, 1);
        writeRational(out, 4260, 100);
        writeRational(out, 105, 1);
        writeRational(out, 50, 1);
        writeRational(out, 780, 100);
        out.flush();

        byte[] tiffBytes = tiff.toByteArray();
        byte[] exifHeader = new byte[] {'E', 'x', 'i', 'f', 0, 0};
        int segmentLength = 2 + exifHeader.length + tiffBytes.length;

        ByteArrayOutputStream app1 = new ByteArrayOutputStream(2 + segmentLength);
        app1.write(0xFF);
        app1.write(0xE1);
        app1.write((segmentLength >> 8) & 0xFF);
        app1.write(segmentLength & 0xFF);
        app1.write(exifHeader);
        app1.write(tiffBytes);
        return app1.toByteArray();
    }

    private static void writeIfdEntry(DataOutputStream out, int tag, int type, int count, int valueOrOffset)
            throws IOException {
        out.writeShort(tag);
        out.writeShort(type);
        out.writeInt(count);
        out.writeInt(valueOrOffset);
    }

    private static void writeRational(DataOutputStream out, int num, int den) throws IOException {
        out.writeInt(num);
        out.writeInt(den);
    }
}
