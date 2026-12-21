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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * End-to-end integration tests for Task T48 (Server-side Non-Destructive Photo Edits,
 * Stickers Catalogue &amp; Edit Presets):
 * <ul>
 *   <li>Landmark stamp stickers require prior landmark unlock ({@code 422 STICKER_NOT_AVAILABLE}).</li>
 *   <li>Rendered {@code EDIT} variants never modify the immutable original photo bytes on S3.</li>
 *   <li>Rendered {@code EDIT} variants strip 100% of GPS and device EXIF metadata, reflect crop
 *       dimensions, and render Vietnamese captions with bundled TTF fonts.</li>
 *   <li>Idempotency, Bean/business validation, and cascading S3 cleanup on {@code DELETE /v1/photos/{id}}.</li>
 * </ul>
 */
class PhotoEditIntegrationTest extends IntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @SpyBean S3StorageAdapter storageAdapter;

    private final Map<String, byte[]> inMemoryBucket = new ConcurrentHashMap<>();
    private UUID destinationId;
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
        landmarkId = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, 'Văn Miếu - Quốc Tử Giám', 'Đống Đa', 'CIRCLE', 21.028511, 105.835536, 250, 'PUBLISHED',
                        'Temple of Literature.', 'CENTRAL', true)
                """, destinationId, "vm-t48-" + destinationId);
        jdbc.update("""
                INSERT INTO landmarks (id, destination_id, name, description, is_checkpoint)
                VALUES (?, ?, 'Khuê Văn Các', 'Pavilion of the Constellation of Literature.', true)
                """, landmarkId, destinationId);
    }

    @AfterEach
    void tearDown() {
        reset(storageAdapter);
        inMemoryBucket.clear();
    }

    @Test
    @DisplayName("T48: Landmark stamp sticker is rejected with 422 STICKER_NOT_AVAILABLE until unlocked via visit landmark API")
    void landmarkStampSticker_requiresUnlockedLandmark() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId);
        UUID photoId = insertReadyPhotoWithS3Original(owner.userId(), visitId, destinationId,
                createJpegWithExifGps(400, 300, 1));
        String stampStickerId = "stk_stamp_" + landmarkId;

        // 1) Before unlock: GET /v1/stickers reports available = false for this landmark stamp
        String beforeStickers = mvc.perform(get("/v1/stickers")
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("private")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode stampBefore = findById(json.readTree(beforeStickers).at("/data"), stampStickerId);
        assertThat(stampBefore).isNotNull();
        assertThat(stampBefore.get("type").asText()).isEqualTo("STAMP");
        assertThat(stampBefore.get("landmarkId").asText()).isEqualTo(landmarkId.toString());
        assertThat(stampBefore.get("allowsText").asBoolean()).isFalse();
        assertThat(stampBefore.get("available").asBoolean()).isFalse();

        // 2) Attempting to apply locked landmark stamp fails with 422 STICKER_NOT_AVAILABLE
        String stampEditBody = """
                {
                  "stickers": [
                    { "stickerId": "%s", "x": 0.72, "y": 0.12, "scale": 1.0, "rotationDegrees": 0 }
                  ]
                }
                """.formatted(stampStickerId);

        mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "edit-locked-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(stampEditBody))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("STICKER_NOT_AVAILABLE"));

        // 3) Unlock landmark L via PUT /v1/visits/{visitId}/landmarks/{landmarkId}
        UUID recognitionId = Ids.newId();
        jdbc.update("""
                INSERT INTO recognition_results
                    (id, user_id, destination_id, landmark_id, photo_id, confidence, presence_confirmed, result_status)
                VALUES (?, ?, ?, ?, ?, 0.94, true, 'MATCHED')
                """, recognitionId, owner.userId(), destinationId, landmarkId, photoId);

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/v1/visits/" + visitId + "/landmarks/" + landmarkId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recognitionId\":\"" + recognitionId + "\"}"))
                .andExpect(status().isCreated());

        // 4) After unlock: GET /v1/stickers reports available = true
        String afterStickers = mvc.perform(get("/v1/stickers")
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode stampAfter = findById(json.readTree(afterStickers).at("/data"), stampStickerId);
        assertThat(stampAfter).isNotNull();
        assertThat(stampAfter.get("available").asBoolean()).isTrue();

        // 5) Applying the unlocked stamp now succeeds with 202 PENDING and renders to READY
        String editResp = mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "edit-unlocked-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(stampEditBody))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.kind").value("EDIT"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        String variantId = json.readTree(editResp).at("/data/id").asText();

        JsonNode readyVariant = pollEditVariantUntilTerminal(owner.token(), photoId, variantId);
        assertThat(readyVariant.get("status").asText()).isEqualTo("READY");
        assertThat(readyVariant.get("url").asText()).startsWith("http").contains("X-Amz-Signature=");
    }

    @Test
    @DisplayName("T48: Rendered EDIT variant leaves original immutable on S3, strips EXIF GPS/device metadata, applies crop and Vietnamese caption")
    void createPhotoEdit_preservesImmutableOriginalAndStripsExifGpsFromRenderedVariant() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId);

        // 600x400 JPEG with Orientation=6 (rotates upright to 400x600) + synthetic Hanoi GPS & device serial EXIF
        byte[] originalJpeg = createJpegWithExifGps(600, 400, 6);
        String originalSha256 = sha256Hex(originalJpeg);
        UUID photoId = insertReadyPhotoWithS3Original(owner.userId(), visitId, destinationId, originalJpeg);
        String originalKey = "photos/" + owner.userId() + "/2026/12/orig-" + photoId + ".jpg";

        String editBody = """
                {
                  "crop": { "x": 0.1, "y": 0.1, "width": 0.5, "height": 0.5 },
                  "rotationDegrees": -0.8,
                  "adjustments": {
                    "exposure": 0.15,
                    "highlights": -0.1,
                    "shadows": 0.1,
                    "temperature": 0.08
                  },
                  "colorPreset": "HANOI_FILM",
                  "stickers": [
                    { "stickerId": "stk_date", "x": 0.18, "y": 0.85, "scale": 1.0, "rotationDegrees": 0, "text": "07 · 11 · 2026" },
                    { "stickerId": "stk_heart_red", "x": 0.82, "y": 0.18, "scale": 0.8, "rotationDegrees": 6 }
                  ],
                  "captions": [
                    {
                      "text": "Một sáng ở Văn Miếu",
                      "fontId": "fnt_handwriting_brush",
                      "color": "#FFF8F1",
                      "x": 0.08,
                      "y": 0.78,
                      "scale": 1.0,
                      "rotationDegrees": -3
                    }
                  ]
                }
                """;

        String resp = mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "edit-full-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(editBody))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.kind").value("EDIT"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        String variantId = json.readTree(resp).at("/data/id").asText();

        JsonNode readyVariant = pollEditVariantUntilTerminal(owner.token(), photoId, variantId);
        assertThat(readyVariant.get("status").asText()).isEqualTo("READY");
        String signedUrl = readyVariant.get("url").asText();
        assertThat(signedUrl).startsWith("http").contains("X-Amz-Signature=").doesNotContain("s3://");

        // 1) Original object bytes on S3 must be byte-for-byte immutable
        assertThat(inMemoryBucket).containsKey(originalKey);
        assertThat(sha256Hex(inMemoryBucket.get(originalKey))).isEqualTo(originalSha256);

        // 2) Rendered EDIT variant exists under its own derived key and has zero EXIF/GPS metadata
        String derivedEditKey = "photos/" + owner.userId() + "/derived/" + photoId + "/edit-" + variantId + ".jpg";
        assertThat(inMemoryBucket).containsKey(derivedEditKey);
        byte[] renderedBytes = inMemoryBucket.get(derivedEditKey);

        Metadata renderedMeta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(renderedBytes));
        assertThat(renderedMeta.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
        assertThat(renderedMeta.getDirectoriesOfType(ExifIFD0Directory.class)).isEmpty();
        assertThat(renderedMeta.getDirectoriesOfType(ExifSubIFDDirectory.class)).isEmpty();

        // 3) Crop dimensions match orientation-normalized (400x600) * (0.5 x 0.5) = 200x300
        BufferedImage renderedImage = ImageIO.read(new ByteArrayInputStream(renderedBytes));
        assertThat(renderedImage).isNotNull();
        assertThat(renderedImage.getWidth()).isEqualTo(200);
        assertThat(renderedImage.getHeight()).isEqualTo(300);

        // 4) DELETE /v1/photos/{id} cascades DB photo_variants and cleans up derived S3 object
        mvc.perform(delete("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNoContent());

        Integer remainingVariants = jdbc.queryForObject(
                "SELECT COUNT(*) FROM photo_variants WHERE photo_id = ?", Integer.class, photoId);
        assertThat(remainingVariants).isZero();

        long deadline = System.currentTimeMillis() + 5_000L;
        while (System.currentTimeMillis() < deadline && inMemoryBucket.containsKey(derivedEditKey)) {
            Thread.sleep(50);
        }
        assertThat(inMemoryBucket).doesNotContainKey(derivedEditKey);
    }

    @Test
    @DisplayName("T48: Idempotency, recipe validation, FAILED photo guard, and GET /v1/edit-presets")
    void idempotencyValidationAndEditPresets() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId);
        UUID photoId = insertReadyPhotoWithS3Original(owner.userId(), visitId, destinationId,
                createJpegWithExifGps(320, 240, 1));

        // GET /v1/edit-presets returns curated colour presets + Vietnamese fonts with public Cache-Control
        mvc.perform(get("/v1/edit-presets")
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("public")))
                .andExpect(jsonPath("$.data.colorPresets[0].id").value("HANOI_FILM"))
                .andExpect(jsonPath("$.data.captionFonts[0].id").value("fnt_handwriting_brush"));

        // Missing Idempotency-Key -> 400
        mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"colorPreset\":\"HANOI_FILM\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REQUIRED"));

        // Same Idempotency-Key + same body -> 202 replay without creating duplicate variant
        String idemKey = "edit-idem-" + UUID.randomUUID();
        String first = mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"colorPreset\":\"SEPIA_1990\"}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String replay = mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"colorPreset\":\"SEPIA_1990\"}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(replay)).isEqualTo(json.readTree(first));
        Integer variantCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM photo_variants WHERE photo_id = ?", Integer.class, photoId);
        assertThat(variantCount).isEqualTo(1);

        // Same Idempotency-Key + different body -> 422 IDEMPOTENCY_KEY_REUSED
        mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"colorPreset\":\"FADED_POSTCARD\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"));

        // Invalid crop (x + width > 1) -> 422
        mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "edit-bad-crop-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"crop\":{\"x\":0.7,\"y\":0.1,\"width\":0.5,\"height\":0.5}}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // Unknown colorPreset -> 422
        mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "edit-bad-preset-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"colorPreset\":\"UNKNOWN_FILTER\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // Bad hex color on caption -> 422
        mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "edit-bad-color-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "captions": [
                                    { "text": "Hi", "fontId": "fnt_sans_clean", "color": "red", "x": 0.2, "y": 0.5 }
                                  ]
                                }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // Text passed on sticker that does not allowText -> 422
        mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "edit-bad-sticker-text-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "stickers": [
                                    { "stickerId": "stk_heart_red", "x": 0.5, "y": 0.5, "text": "Disallowed" }
                                  ]
                                }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // > 5 captions -> 422
        String sixCaptions = """
                {
                  "captions": [
                    { "text": "1", "fontId": "fnt_sans_clean", "x": 0.1, "y": 0.1 },
                    { "text": "2", "fontId": "fnt_sans_clean", "x": 0.1, "y": 0.2 },
                    { "text": "3", "fontId": "fnt_sans_clean", "x": 0.1, "y": 0.3 },
                    { "text": "4", "fontId": "fnt_sans_clean", "x": 0.1, "y": 0.4 },
                    { "text": "5", "fontId": "fnt_sans_clean", "x": 0.1, "y": 0.5 },
                    { "text": "6", "fontId": "fnt_sans_clean", "x": 0.1, "y": 0.6 }
                  ]
                }
                """;
        mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "edit-6-captions-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sixCaptions))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // Editing a FAILED photo -> 409 INVALID_PHOTO_STATE
        UUID failedPhotoId = Ids.newId();
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processing_error_code, processed_at)
                VALUES (?, ?, ?, ?, ?, now(), 'DESTINATION', 'FAILED', 'INVALID_IMAGE', now())
                """, failedPhotoId, owner.userId(), visitId, destinationId,
                "s3://hanoilens-media/photos/" + owner.userId() + "/2026/12/bad-" + failedPhotoId + ".jpg");

        mvc.perform(post("/v1/photos/" + failedPhotoId + "/edits")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "edit-failed-photo-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"colorPreset\":\"HANOI_FILM\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("INVALID_PHOTO_STATE"));
    }

    private JsonNode pollEditVariantUntilTerminal(String token, UUID photoId, String variantId) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000L;
        JsonNode latest = null;
        while (System.currentTimeMillis() < deadline) {
            String resp = mvc.perform(get("/v1/photos/" + photoId)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            JsonNode variants = json.readTree(resp).at("/data/variants");
            latest = findById(variants, variantId);
            if (latest != null) {
                String status = latest.get("status").asText();
                if ("READY".equals(status) || "FAILED".equals(status)) {
                    return latest;
                }
            }
            Thread.sleep(100);
        }
        throw new AssertionError("EDIT variant did not reach READY/FAILED within timeout; last=" + latest);
    }

    private static JsonNode findById(JsonNode array, String id) {
        if (array == null || !array.isArray()) {
            return null;
        }
        for (JsonNode item : array) {
            if (id.equals(item.path("id").asText())) {
                return item;
            }
        }
        return null;
    }

    private record UserSession(UUID userId, String token) {
    }

    private UserSession registerAndLogin() throws Exception {
        String email = "t48-" + UUID.randomUUID() + "@example.com";
        String reg = mvc.perform(post("/v1/auth/register").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"PhotoEditor\",\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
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

    private UUID insertActiveVisit(UUID userId, UUID dstId) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at)
                VALUES (?, ?, ?, 'ACTIVE', 'DESTINATION', now() - interval '15 minutes')
                """, id, userId, dstId);
        return id;
    }

    private UUID insertReadyPhotoWithS3Original(UUID userId, UUID visitId, UUID dstId, byte[] originalBytes) {
        UUID id = Ids.newId();
        String originalKey = "photos/" + userId + "/2026/12/orig-" + id + ".jpg";
        inMemoryBucket.put(originalKey, originalBytes.clone());

        String originalUri = "s3://hanoilens-media/" + originalKey;
        String thumbUri = "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/thumb.jpg";
        String previewUri = "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/preview.jpg";
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, ?, 'DESTINATION', 'READY', ?, ?, ?)
                """, id, userId, visitId, dstId, originalUri,
                Timestamp.from(now), Timestamp.from(now), thumbUri, previewUri);
        return id;
    }

    private static String sha256Hex(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(data));
    }

    /** Builds a real JPEG carrying synthetic Hanoi GPS coordinates, device Make/Model/Serial, and EXIF Orientation. */
    private static byte[] createJpegWithExifGps(int width, int height, int orientation) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(new Color(40, 110, 175));
            g.fillRect(0, 0, width, height / 2);
            g.setColor(new Color(185, 85, 55));
            g.fillRect(0, height / 2, width, height - height / 2);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream jpegOut = new ByteArrayOutputStream();
        assertThat(ImageIO.write(img, "jpeg", jpegOut)).isTrue();
        byte[] rawJpeg = jpegOut.toByteArray();

        byte[] app1 = buildExifApp1Segment(orientation);
        ByteArrayOutputStream combined = new ByteArrayOutputStream(rawJpeg.length + app1.length);
        combined.write(rawJpeg, 0, 2); // SOI (FF D8)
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
