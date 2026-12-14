package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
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
 * Integration tests for Task T47 photo management endpoints:
 * {@code GET /v1/photos/{photoId}}, {@code GET /v1/visits/{visitId}/photos},
 * {@code PATCH /v1/photos/{photoId}}, and {@code DELETE /v1/photos/{photoId}}.
 */
class PhotoManagementIntegrationTest extends IntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @SpyBean S3StorageAdapter storageAdapter;

    private UUID destinationId;
    private UUID landmarkId;
    private UUID otherDestinationId;
    private UUID otherLandmarkId;

    @BeforeEach
    void setUp() {
        doNothing().when(storageAdapter).deleteObject(any());

        destinationId = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, 'Văn Miếu - Quốc Tử Giám', 'Đống Đa', 'CIRCLE', 21.028511, 105.835536, 250, 'PUBLISHED',
                        'Temple of Literature.', 'CENTRAL', true)
                """, destinationId, "vm-t47-" + destinationId);

        landmarkId = Ids.newId();
        jdbc.update("""
                INSERT INTO landmarks (id, destination_id, name, is_checkpoint, location_geom)
                VALUES (?, ?, 'Khuê Văn Các', true, ST_SetSRID(ST_MakePoint(105.835912, 21.027984), 4326))
                """, landmarkId, destinationId);

        otherDestinationId = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, 'Hồ Hoàn Kiếm', 'Hoàn Kiếm', 'CIRCLE', 21.028774, 105.852314, 250, 'PUBLISHED',
                        'Hoan Kiem Lake.', 'CENTRAL', true)
                """, otherDestinationId, "hk-t47-" + otherDestinationId);

        otherLandmarkId = Ids.newId();
        jdbc.update("""
                INSERT INTO landmarks (id, destination_id, name, is_checkpoint, location_geom)
                VALUES (?, ?, 'Tháp Rùa', true, ST_SetSRID(ST_MakePoint(105.852350, 21.027800), 4326))
                """, otherLandmarkId, otherDestinationId);
    }

    @Test
    @DisplayName("T47: Photo responses return short-lived signed GET URLs (300..600s) and never leak s3:// or original keys")
    void photoResponses_signVariantsWithShortTtlAndNeverLeakObjectKeys() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertVisit(owner.userId(), destinationId, "EXACT");
        UUID photoId = insertReadyPhoto(owner.userId(), visitId, destinationId, landmarkId, "EXACT", Instant.now());

        String rawOriginalKey = "photos/" + owner.userId() + "/2026/12/orig-" + photoId + ".jpg";

        String getResp = mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(photoId.toString()))
                .andExpect(jsonPath("$.data.status").value("READY"))
                .andExpect(jsonPath("$.data.variants.length()").value(2))
                .andReturn().getResponse().getContentAsString();

        assertThat(getResp)
                .doesNotContain("s3://")
                .doesNotContain("originalAssetUrl")
                .doesNotContain("original_asset_url")
                .doesNotContain(rawOriginalKey);

        JsonNode variants = json.readTree(getResp).at("/data/variants");
        for (JsonNode variant : variants) {
            assertThat(variant.get("kind").asText()).isIn("THUMBNAIL", "PREVIEW");
            assertThat(variant.get("status").asText()).isEqualTo("READY");
            String url = variant.get("url").asText();
            assertThat(url).startsWith("http://").contains("X-Amz-Signature=");
            assertThat(extractAmzExpires(url)).isBetween(300L, 600L);
        }

        String listResp = mvc.perform(get("/v1/visits/" + visitId + "/photos")
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(listResp)
                .doesNotContain("s3://")
                .doesNotContain("originalAssetUrl")
                .doesNotContain(rawOriginalKey);
    }

    @Test
    @DisplayName("T47: GET /v1/visits/{visitId}/photos paginates strictly in capture order (capturedAt ASC, id ASC)")
    void listVisitPhotos_paginatesInCaptureOrder() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertVisit(owner.userId(), destinationId, "DESTINATION");

        Instant t1 = Instant.parse("2026-12-01T08:00:00Z");
        Instant t2 = Instant.parse("2026-12-01T09:00:00Z");
        Instant t3 = Instant.parse("2026-12-01T10:00:00Z");

        // Insert out of capture order to verify SQL ordering
        UUID p3 = insertReadyPhoto(owner.userId(), visitId, destinationId, null, "DESTINATION", t3);
        UUID p1 = insertReadyPhoto(owner.userId(), visitId, destinationId, null, "DESTINATION", t1);
        UUID p2 = insertReadyPhoto(owner.userId(), visitId, destinationId, null, "DESTINATION", t2);

        String page1 = mvc.perform(get("/v1/visits/" + visitId + "/photos")
                        .param("limit", "2")
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(p1.toString()))
                .andExpect(jsonPath("$.data[1].id").value(p2.toString()))
                .andExpect(jsonPath("$.pagination.hasMore").value(true))
                .andExpect(jsonPath("$.pagination.nextCursor").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        String cursor = json.readTree(page1).at("/pagination/nextCursor").asText();

        mvc.perform(get("/v1/visits/" + visitId + "/photos")
                        .param("limit", "2")
                        .param("cursor", cursor)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(p3.toString()))
                .andExpect(jsonPath("$.pagination.hasMore").value(false))
                .andExpect(jsonPath("$.pagination.nextCursor").doesNotExist());

        // Invalid cursor & limit rejected cleanly with 400
        mvc.perform(get("/v1/visits/" + visitId + "/photos")
                        .param("cursor", "not-valid-base64")
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_CURSOR"));

        mvc.perform(get("/v1/visits/" + visitId + "/photos")
                        .param("limit", "51")
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_LIMIT"));
    }

    @Test
    @DisplayName("T47: Location projection obeys NONE/DISTRICT/DESTINATION/APPROXIMATE/EXACT privacy policy")
    void locationProjection_respectsEveryLocationPrecisionLevel() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertVisit(owner.userId(), destinationId, "EXACT");

        UUID nonePhoto = insertReadyPhoto(owner.userId(), visitId, destinationId, landmarkId, "NONE", Instant.now());
        UUID districtPhoto = insertReadyPhoto(owner.userId(), visitId, destinationId, landmarkId, "DISTRICT", Instant.now());
        UUID destPhoto = insertReadyPhoto(owner.userId(), visitId, destinationId, landmarkId, "DESTINATION", Instant.now());
        UUID approxPhoto = insertReadyPhoto(owner.userId(), visitId, destinationId, landmarkId, "APPROXIMATE", Instant.now());
        UUID exactWithLandmark = insertReadyPhoto(owner.userId(), visitId, destinationId, landmarkId, "EXACT", Instant.now());
        UUID exactWithoutLandmark = insertReadyPhoto(owner.userId(), visitId, destinationId, null, "EXACT", Instant.now());

        // NONE, DISTRICT, DESTINATION -> no coordinates exposed
        for (UUID hiddenCoordPhoto : new UUID[] {nonePhoto, districtPhoto, destPhoto}) {
            mvc.perform(get("/v1/photos/" + hiddenCoordPhoto)
                            .header("Authorization", "Bearer " + owner.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.location").doesNotExist());
        }

        // APPROXIMATE -> coarsened 2-decimal destination center (21.03, 105.84), never exact landmark point
        mvc.perform(get("/v1/photos/" + approxPhoto)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.location.latitude").value(21.03))
                .andExpect(jsonPath("$.data.location.longitude").value(105.84));

        // EXACT with landmark -> public landmark position (21.027984, 105.835912)
        mvc.perform(get("/v1/photos/" + exactWithLandmark)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.location.latitude").value(21.027984))
                .andExpect(jsonPath("$.data.location.longitude").value(105.835912));

        // EXACT without landmark -> destination public center (21.028511, 105.835536)
        mvc.perform(get("/v1/photos/" + exactWithoutLandmark)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.location.latitude").value(21.028511))
                .andExpect(jsonPath("$.data.location.longitude").value(105.835536));
    }

    @Test
    @DisplayName("T47: PATCH /v1/photos/{id} updates editable metadata, allows downgrading precision, blocks escalation")
    void updatePhoto_updatesMetadataAndBlocksPrecisionEscalation() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertVisit(owner.userId(), destinationId, "EXACT");
        UUID photoId = insertReadyPhoto(owner.userId(), visitId, destinationId, null, "EXACT", Instant.now());

        // 1. Update caption, landmarkId, techniqueTags (deduped/trimmed), and downgrade EXACT -> DISTRICT
        String patchResp = mvc.perform(patch("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "caption": "  Morning at Khuê Văn Các  ",
                                  "landmarkId": "%s",
                                  "locationPrecision": "DISTRICT",
                                  "techniqueTags": ["SYMMETRY", " FRAMING ", "SYMMETRY"]
                                }
                                """.formatted(landmarkId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.caption").value("Morning at Khuê Văn Các"))
                .andExpect(jsonPath("$.data.landmarkId").value(landmarkId.toString()))
                .andExpect(jsonPath("$.data.locationPrecision").value("DISTRICT"))
                .andExpect(jsonPath("$.data.location").doesNotExist())
                .andExpect(jsonPath("$.data.techniqueTags.length()").value(2))
                .andExpect(jsonPath("$.data.techniqueTags[0]").value("SYMMETRY"))
                .andExpect(jsonPath("$.data.techniqueTags[1]").value("FRAMING"))
                .andReturn().getResponse().getContentAsString();
        assertThat(patchResp).doesNotContain("s3://");

        // 2. Attempting to escalate precision DISTRICT -> EXACT must fail with 422 PRECISION_ESCALATION
        mvc.perform(patch("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locationPrecision\":\"EXACT\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("PRECISION_ESCALATION"));

        // 3. Clearing landmarkId via explicit null succeeds
        mvc.perform(patch("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"landmarkId\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.landmarkId").doesNotExist());

        // 4. Cross-destination landmarkId is rejected with 422
        mvc.perform(patch("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"landmarkId\":\"" + otherLandmarkId + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // 5. Empty PATCH body {} is rejected with 422 (minProperties: 1)
        mvc.perform(patch("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("T47: DELETE /v1/photos/{id} removes DB row (204), returns 404 thereafter, and cleans S3 objects after commit")
    void deletePhoto_deletesRecordAndCleansUpAllS3Objects() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertVisit(owner.userId(), destinationId, "DESTINATION");
        UUID photoId = insertReadyPhoto(owner.userId(), visitId, destinationId, null, "DESTINATION", Instant.now());

        String originalKey = "photos/" + owner.userId() + "/2026/12/orig-" + photoId + ".jpg";
        String thumbKey = "photos/" + owner.userId() + "/derived/" + photoId + "/thumb.jpg";
        String previewKey = "photos/" + owner.userId() + "/derived/" + photoId + "/preview.jpg";

        mvc.perform(delete("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNoContent());

        // Subsequent GET returns 404
        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNotFound());

        // Post-commit listener must delete original, thumbnail, and preview keys
        verify(storageAdapter).deleteObject(originalKey);
        verify(storageAdapter).deleteObject(thumbKey);
        verify(storageAdapter).deleteObject(previewKey);
    }

    private record UserSession(UUID userId, String token) {
    }

    private UserSession registerAndLogin() throws Exception {
        String email = "t47-" + UUID.randomUUID() + "@example.com";
        String reg = mvc.perform(post("/v1/auth/register").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"PhotoOwner\",\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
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

    private UUID insertVisit(UUID userId, UUID dstId, String precision) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at)
                VALUES (?, ?, ?, 'ACTIVE', ?, now())
                """, id, userId, dstId, precision);
        return id;
    }

    private UUID insertReadyPhoto(
            UUID userId, UUID visitId, UUID dstId, UUID lmkId, String precision, Instant capturedAt) {
        UUID id = Ids.newId();
        String originalUri = "s3://hanoilens-media/photos/" + userId + "/2026/12/orig-" + id + ".jpg";
        String thumbUri = "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/thumb.jpg";
        String previewUri = "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/preview.jpg";
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, landmark_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'READY', ?, ?, ?)
                """, id, userId, visitId, dstId, lmkId, originalUri,
                Timestamp.from(capturedAt), precision, Timestamp.from(capturedAt), thumbUri, previewUri);
        return id;
    }

    private static long extractAmzExpires(String presignedUrl) {
        return Arrays.stream(URI.create(presignedUrl).getRawQuery().split("&"))
                .filter(p -> p.startsWith("X-Amz-Expires="))
                .map(p -> p.substring("X-Amz-Expires=".length()))
                .map(Long::parseLong)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Presigned URL missing X-Amz-Expires: " + presignedUrl));
    }
}
