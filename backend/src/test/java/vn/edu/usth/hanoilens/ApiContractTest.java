package vn.edu.usth.hanoilens;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Contract tests: validates live MockMvc responses across Nearby Destinations,
 * Events, Auth, Profile, Visits, and Admin error envelopes against {@code backend/openapi.yaml}.
 */
class ApiContractTest extends IntegrationTestBase {

    private static final ResultMatcher MATCHES_SPEC =
            openApi().isValid(Path.of("openapi.yaml").toAbsolutePath().toUri().toString());

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    JdbcTemplate jdbc;

    // ---- 1. Nearby Destinations & Public Events ----------------------------------------------------

    @Test
    void nearbyDestinationsMatchesSpec() throws Exception {
        mvc.perform(get("/v1/destinations/nearby")
                        .param("latitude", "21.0279")
                        .param("longitude", "105.8523")
                        .param("radiusMeters", "1000"))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC);
    }

    @Test
    void listEventsMatchesSpec() throws Exception {
        mvc.perform(get("/v1/events").param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC);
    }

    @Test
    void eventDetailNotFoundMatchesSpec() throws Exception {
        mvc.perform(get("/v1/events/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(MATCHES_SPEC);
    }

    // ---- 2. Login, Visits & Admin Error Envelopes --------------------------------------------------

    // ---- 2. Visits & Admin Error Envelopes (Authenticated) -----------------------------------------

    @Test
    void authenticatedErrorEnvelopesMatchSpec() throws Exception {
        String email = "contract-" + UUID.randomUUID() + "@hanoilens.test";
        String password = "StrongPassword123!";

        // Tạo tài khoản & lấy token
        String registerBody = objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", password,
                "displayName", "Contract Tester"));
        mvc.perform(post("/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isCreated())
                .andExpect(MATCHES_SPEC);

        String loginBody = objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", password));
        MvcResult loginResult = mvc.perform(post("/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC)
                .andReturn();

        JsonNode loginJson = objectMapper.readTree(loginResult.getResponse().getContentAsString());
        String accessToken = loginJson.path("data").path("accessToken").asText();

        // Private visit not found (404 ErrorResponse)
        mvc.perform(get("/v1/visits/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound())
                .andExpect(MATCHES_SPEC);

        // Admin route rejected for normal user (403 ErrorResponse)
        mvc.perform(get("/v1/admin/event-imports/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isForbidden())
                .andExpect(MATCHES_SPEC);
    }

    @Test
    void authAndProfileLifecycleMatchSpec() throws Exception {
        String email = "contract-profile-" + UUID.randomUUID() + "@hanoilens.test";
        String password = "StrongPassword123!";

        String registerBody = objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", password,
                "displayName", "Contract Tester"));
        mvc.perform(post("/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isCreated())
                .andExpect(MATCHES_SPEC);

        String loginBody = objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", password));
        MvcResult loginResult = mvc.perform(post("/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC)
                .andReturn();

        String accessToken = objectMapper.readTree(loginResult.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        mvc.perform(get("/v1/me")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC);

        String patchBody = "{\"displayName\":\"Contract Updated\",\"defaultLocationPrecision\":\"DISTRICT\",\"autoJourneyAlbum\":false}";
        mvc.perform(patch("/v1/me")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patchBody))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC);
    }

    // ---- 3. Unauthenticated Error Envelopes (401) --------------------------------------------------

    @Test
    void unauthenticatedPrivateEndpointsMatchSpec() throws Exception {
        mvc.perform(get("/v1/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(MATCHES_SPEC);

        mvc.perform(get("/v1/visits/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(MATCHES_SPEC);

        mvc.perform(get("/v1/admin/event-imports/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(MATCHES_SPEC);
    }

    // ---- 4. Photo Management Lifecycle (Task T47) --------------------------------------------------

    @Test
    void photoManagementEndpointsMatchSpec() throws Exception {
        String email = "contract-photo-" + UUID.randomUUID() + "@hanoilens.test";
        String password = "StrongPassword123!";

        MvcResult regResult = mvc.perform(post("/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email, "password", password, "displayName", "Photo Contract"))))
                .andExpect(status().isCreated())
                .andExpect(MATCHES_SPEC)
                .andReturn();
        UUID userId = UUID.fromString(
                objectMapper.readTree(regResult.getResponse().getContentAsString()).at("/data/id").asText());

        MvcResult loginResult = mvc.perform(post("/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC)
                .andReturn();
        String accessToken = objectMapper.readTree(loginResult.getResponse().getContentAsString())
                .at("/data/accessToken").asText();

        UUID destinationId = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, 'Contract Heritage', 'Ba Đình', 'CIRCLE', 21.0352, 105.8403, 250, 'PUBLISHED',
                        'Contract test site.', 'CENTRAL', false)
                """, destinationId, "contract-pht-" + destinationId);

        UUID visitId = Ids.newId();
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at)
                VALUES (?, ?, ?, 'ACTIVE', 'EXACT', now())
                """, visitId, userId, destinationId);

        UUID photoId = Ids.newId();
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, ?, 'EXACT', 'READY', ?, ?, ?)
                """, photoId, userId, visitId, destinationId,
                "s3://hanoilens-media/photos/" + userId + "/2026/12/" + photoId + ".jpg",
                Timestamp.from(now), Timestamp.from(now),
                "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/thumb.jpg",
                "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/preview.jpg");

        // Unauthenticated (401)
        mvc.perform(get("/v1/photos/" + photoId)).andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);
        mvc.perform(get("/v1/visits/" + visitId + "/photos")).andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);
        mvc.perform(patch("/v1/photos/" + photoId).contentType(MediaType.APPLICATION_JSON).content("{\"caption\":\"Hi\"}"))
                .andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);
        mvc.perform(delete("/v1/photos/" + photoId)).andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);

        // Not Found (404)
        UUID missingId = UUID.randomUUID();
        mvc.perform(get("/v1/photos/" + missingId).header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);
        mvc.perform(get("/v1/visits/" + missingId + "/photos").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);
        mvc.perform(patch("/v1/photos/" + missingId).header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"caption\":\"Hi\"}"))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);
        mvc.perform(delete("/v1/photos/" + missingId).header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);

        // GET /v1/photos/{photoId} (200)
        mvc.perform(get("/v1/photos/" + photoId).header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);

        // GET /v1/visits/{visitId}/photos (200)
        mvc.perform(get("/v1/visits/" + visitId + "/photos").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);

        // PATCH /v1/photos/{photoId} (200)
        mvc.perform(patch("/v1/photos/" + photoId).header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"caption\":\"Sunrise\",\"locationPrecision\":\"DISTRICT\",\"techniqueTags\":[\"FRAMING\"]}"))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);

        // PATCH /v1/photos/{photoId} precision escalation (422)
        mvc.perform(patch("/v1/photos/" + photoId).header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locationPrecision\":\"EXACT\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(MATCHES_SPEC);

        // DELETE /v1/photos/{photoId} (204)
        mvc.perform(delete("/v1/photos/" + photoId).header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNoContent()).andExpect(MATCHES_SPEC);
    }

    @Test
    void recapEndpointsMatchSpec() throws Exception {
        String email = "contract-recap-" + UUID.randomUUID() + "@example.com";
        String reg = mvc.perform(post("/v1/auth/register").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"RecapContract\",\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID userId = UUID.fromString(objectMapper.readTree(reg).at("/data/id").asText());
        String login = mvc.perform(post("/v1/auth/login").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String accessToken = objectMapper.readTree(login).at("/data/accessToken").asText();

        UUID dstId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, is_featured)
                VALUES (?, ?, 'Contract Recap Heritage', 'Hoàn Kiếm', 'CIRCLE', 21.0287, 105.8523, 250, 'PUBLISHED',
                        'Heritage for recap contract test.', true)
                """, dstId, "contract-rcp-" + dstId);
        UUID visitId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at)
                VALUES (?, ?, ?, 'ACTIVE', 'DESTINATION', now() - interval '10 minutes')
                """, visitId, userId, dstId);
        UUID photoId = UUID.randomUUID();
        String origUri = "s3://hanoilens-media/photos/" + userId + "/2026/12/orig-" + photoId + ".jpg";
        String thumbUri = "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/thumb.jpg";
        String previewUri = "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/preview.jpg";
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, now(), 'DESTINATION', 'READY', now(), ?, ?)
                """, photoId, userId, visitId, dstId, origUri, thumbUri, previewUri);

        // POST /v1/visits/{visitId}/end (202 with PENDING recap)
        String endResp = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Idempotency-Key", "end-contract-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Contract walk\"}"))
                .andExpect(status().isAccepted())
                .andExpect(MATCHES_SPEC)
                .andReturn().getResponse().getContentAsString();
        String recapId = objectMapper.readTree(endResp).at("/data/recap/id").asText();

        // Wait briefly for async recap generation to complete so READY payload is also validated
        long deadline = System.currentTimeMillis() + 5_000L;
        while (System.currentTimeMillis() < deadline) {
            String r = mvc.perform(get("/v1/recaps/" + recapId).header("Authorization", "Bearer " + accessToken))
                    .andExpect(status().isOk())
                    .andExpect(MATCHES_SPEC)
                    .andReturn().getResponse().getContentAsString();
            if ("READY".equals(objectMapper.readTree(r).at("/data/status").asText())) {
                break;
            }
            Thread.sleep(50);
        }

        // Unauthenticated (401)
        mvc.perform(get("/v1/recaps")).andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);
        mvc.perform(get("/v1/recaps/" + recapId)).andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);
        mvc.perform(patch("/v1/recaps/" + recapId).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Hi\"}"))
                .andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);
        mvc.perform(post("/v1/recaps/" + recapId + "/regenerate").header("Idempotency-Key", "regen-unauth-1234"))
                .andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);

        // Not Found (404)
        UUID missingId = UUID.randomUUID();
        mvc.perform(get("/v1/recaps/" + missingId).header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);
        mvc.perform(patch("/v1/recaps/" + missingId).header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Hi\"}"))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);
        mvc.perform(post("/v1/recaps/" + missingId + "/regenerate")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Idempotency-Key", "regen-missing-" + UUID.randomUUID()))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);

        // GET /v1/recaps (200)
        mvc.perform(get("/v1/recaps").param("type", "DESTINATION").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);

        // PATCH /v1/recaps/{recapId} (200) including explicit null clears for title/note
        mvc.perform(patch("/v1/recaps/" + recapId).header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"My Walk\",\"note\":\"Great morning\"}"))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);
        mvc.perform(patch("/v1/recaps/" + recapId).header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":null,\"note\":null}"))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);

        // POST /v1/recaps/{recapId}/regenerate (202)
        mvc.perform(post("/v1/recaps/" + recapId + "/regenerate")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Idempotency-Key", "regen-contract-" + UUID.randomUUID()))
                .andExpect(status().isAccepted()).andExpect(MATCHES_SPEC);

        // POST /v1/visits/{visitId}/end with autoJourneyAlbum = false -> recap: null matches spec
        mvc.perform(patch("/v1/me").header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"autoJourneyAlbum\":false}"))
                .andExpect(status().isOk());
        UUID secondVisit = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at)
                VALUES (?, ?, ?, 'ACTIVE', 'DESTINATION', now() - interval '5 minutes')
                """, secondVisit, userId, dstId);
        mvc.perform(post("/v1/visits/" + secondVisit + "/end")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Idempotency-Key", "end-no-recap-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(MATCHES_SPEC);
    }

    // ---- 7. Photo Edits, Stickers & Edit Presets (T48) ---------------------------------------------

    @Test
    void photoEditsAndCatalogueMatchSpec() throws Exception {
        String email = "contract-edit-" + UUID.randomUUID() + "@hanoilens.test";
        String password = "StrongPassword123!";
        String regResp = mvc.perform(post("/v1/auth/register").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email, "password", password, "displayName", "Edit Contract"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID userId = UUID.fromString(objectMapper.readTree(regResp).at("/data/id").asText());

        String loginResp = mvc.perform(post("/v1/auth/login").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String accessToken = objectMapper.readTree(loginResp).at("/data/accessToken").asText();

        UUID dstId = Ids.newId();
        UUID landmarkId = Ids.newId();
        UUID visitId = Ids.newId();
        UUID photoId = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, is_featured)
                VALUES (?, ?, 'Contract Edit Heritage', 'Hoàn Kiếm', 'CIRCLE', 21.0287, 105.8524, 250, 'PUBLISHED',
                        'Sword Lake.', true)
                """, dstId, "hk-edit-contract-" + dstId);
        jdbc.update("""
                INSERT INTO landmarks (id, destination_id, name, description, is_checkpoint)
                VALUES (?, ?, 'Tháp Rùa', 'Turtle Tower.', true)
                """, landmarkId, dstId);
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at)
                VALUES (?, ?, ?, 'ACTIVE', 'DESTINATION', now())
                """, visitId, userId, dstId);
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, ?, 'DESTINATION', 'READY', ?, ?, ?)
                """, photoId, userId, visitId, dstId,
                "s3://hanoilens-media/photos/" + userId + "/2026/12/" + photoId + ".jpg",
                Timestamp.from(now), Timestamp.from(now),
                "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/thumb.jpg",
                "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/preview.jpg");

        // Unauthenticated (401)
        mvc.perform(get("/v1/stickers")).andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);
        mvc.perform(get("/v1/edit-presets")).andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);
        mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Idempotency-Key", "edit-unauth-123456")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"colorPreset\":\"HANOI_FILM\"}"))
                .andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);

        // GET /v1/stickers & GET /v1/edit-presets (200)
        mvc.perform(get("/v1/stickers").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);
        mvc.perform(get("/v1/edit-presets").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);

        // POST /v1/photos/{photoId}/edits -> 404 on unknown photo
        mvc.perform(post("/v1/photos/" + UUID.randomUUID() + "/edits")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Idempotency-Key", "edit-missing-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"colorPreset\":\"HANOI_FILM\"}"))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);

        // POST /v1/photos/{photoId}/edits -> 422 STICKER_NOT_AVAILABLE on locked landmark stamp
        mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Idempotency-Key", "edit-locked-contract-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stickers\":[{\"stickerId\":\"stk_stamp_" + landmarkId + "\",\"x\":0.5,\"y\":0.5}]}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(MATCHES_SPEC);

        // POST /v1/photos/{photoId}/edits -> 202 PENDING
        mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Idempotency-Key", "edit-ok-contract-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "crop": { "x": 0.05, "y": 0.08, "width": 0.9, "height": 0.84 },
                                  "rotationDegrees": -0.8,
                                  "adjustments": { "exposure": 0.2, "highlights": -0.15, "shadows": 0.1, "temperature": 0.05 },
                                  "colorPreset": "HANOI_FILM",
                                  "stickers": [
                                    { "stickerId": "stk_date", "x": 0.05, "y": 0.86, "scale": 1.0, "rotationDegrees": 0, "text": "07 · 11 · 2026" }
                                  ],
                                  "captions": [
                                    { "text": "Một sáng ở Hà Nội", "fontId": "fnt_handwriting_brush", "color": "#FFF8F1", "x": 0.08, "y": 0.78, "scale": 1.0, "rotationDegrees": -3 }
                                  ]
                                }
                                """))
                .andExpect(status().isAccepted()).andExpect(MATCHES_SPEC);
    }

    // ---- 8. Watermarked Photo Exports (T40) --------------------------------------------------------

    @Test
    void photoExportsMatchSpec() throws Exception {
        String email = "contract-export-" + UUID.randomUUID() + "@hanoilens.test";
        String password = "StrongPassword123!";
        String regResp = mvc.perform(post("/v1/auth/register").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email, "password", password, "displayName", "Export Contract"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID userId = UUID.fromString(objectMapper.readTree(regResp).at("/data/id").asText());

        String loginResp = mvc.perform(post("/v1/auth/login").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String accessToken = objectMapper.readTree(loginResp).at("/data/accessToken").asText();

        UUID dstId = Ids.newId();
        UUID visitId = Ids.newId();
        UUID photoId = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, is_featured)
                VALUES (?, ?, 'Contract Export Heritage', 'Hoàn Kiếm', 'CIRCLE', 21.0287, 105.8524, 250, 'PUBLISHED',
                        'Sword Lake.', true)
                """, dstId, "hk-exp-contract-" + dstId);
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at)
                VALUES (?, ?, ?, 'ACTIVE', 'DESTINATION', now())
                """, visitId, userId, dstId);
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, ?, 'DESTINATION', 'READY', ?, ?, ?)
                """, photoId, userId, visitId, dstId,
                "s3://hanoilens-media/photos/" + userId + "/2026/12/" + photoId + ".jpg",
                Timestamp.from(now), Timestamp.from(now),
                "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/thumb.jpg",
                "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/preview.jpg");

        // Unauthenticated (401)
        mvc.perform(post("/v1/photos/" + photoId + "/exports")
                        .header("Idempotency-Key", "exp-unauth-123456")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"style\":\"POSTCARD\",\"locationPrecision\":\"DESTINATION\",\"format\":\"JPEG\"}"))
                .andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);
        mvc.perform(get("/v1/exports/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);

        // Not found (404)
        mvc.perform(post("/v1/photos/" + UUID.randomUUID() + "/exports")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Idempotency-Key", "exp-missing-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"style\":\"POSTCARD\",\"locationPrecision\":\"DESTINATION\",\"format\":\"JPEG\"}"))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);
        mvc.perform(get("/v1/exports/" + UUID.randomUUID()).header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);

        // Precision escalation (422)
        mvc.perform(post("/v1/photos/" + photoId + "/exports")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Idempotency-Key", "exp-esc-contract-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"style\":\"POSTCARD\",\"fields\":[\"DESTINATION\"],\"locationPrecision\":\"EXACT\",\"format\":\"JPEG\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(MATCHES_SPEC);

        // Valid export request -> 202 PENDING
        String createdResp = mvc.perform(post("/v1/photos/" + photoId + "/exports")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Idempotency-Key", "exp-ok-contract-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "style": "POSTCARD",
                                  "fields": ["DESTINATION", "DISTRICT", "CAPTURED_AT"],
                                  "locationPrecision": "DISTRICT",
                                  "format": "JPEG",
                                  "quality": 90
                                }
                                """))
                .andExpect(status().isAccepted()).andExpect(MATCHES_SPEC)
                .andReturn().getResponse().getContentAsString();
        String exportId = objectMapper.readTree(createdResp).at("/data/id").asText();

        // GET /v1/exports/{exportId} -> 200
        mvc.perform(get("/v1/exports/" + exportId).header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);
    }

    // ---- 9. Journey Albums & Album Exports (T49) ---------------------------------------------------

    @Test
    void albumsAndExportsMatchSpec() throws Exception {
        String email = "contract-album-" + UUID.randomUUID() + "@hanoilens.test";
        String password = "StrongPassword123!";
        String regResp = mvc.perform(post("/v1/auth/register").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email, "password", password, "displayName", "Album Contract"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID userId = UUID.fromString(objectMapper.readTree(regResp).at("/data/id").asText());

        String loginResp = mvc.perform(post("/v1/auth/login").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String accessToken = objectMapper.readTree(loginResp).at("/data/accessToken").asText();

        UUID dstId = Ids.newId();
        UUID visitId = Ids.newId();
        UUID photoId = Ids.newId();
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, is_featured)
                VALUES (?, ?, 'Contract Album Heritage', 'Đống Đa', 'CIRCLE', 21.0285, 105.8355, 250, 'PUBLISHED',
                        'Temple of Literature.', true)
                """, dstId, "vm-alb-contract-" + dstId);
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at, ended_at)
                VALUES (?, ?, ?, 'ENDED', 'DESTINATION', now() - interval '15 minutes', now())
                """, visitId, userId, dstId);
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, ?, 'DESTINATION', 'READY', ?, ?, ?)
                """, photoId, userId, visitId, dstId,
                "s3://hanoilens-media/photos/" + userId + "/2026/12/" + photoId + ".jpg",
                Timestamp.from(now), Timestamp.from(now),
                "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/thumb.jpg",
                "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/preview.jpg");

        // Unauthenticated (401)
        mvc.perform(get("/v1/albums")).andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);
        mvc.perform(post("/v1/albums")
                        .header("Idempotency-Key", "alb-unauth-123456")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Test",
                                "visitIds", List.of(visitId.toString()),
                                "photoIds", List.of(photoId.toString()),
                                "layout", "TIMELINE",
                                "locationPrecision", "DESTINATION"))))
                .andExpect(status().isUnauthorized()).andExpect(MATCHES_SPEC);

        // Not found (404)
        mvc.perform(get("/v1/albums/" + UUID.randomUUID()).header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);

        // POST /v1/albums -> 202 PENDING
        String createdJson = mvc.perform(post("/v1/albums")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Idempotency-Key", "alb-ok-contract-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Một sáng ở Văn Miếu",
                                "visitIds", List.of(visitId.toString()),
                                "photoIds", List.of(photoId.toString()),
                                "layout", "TIMELINE",
                                "locationPrecision", "DESTINATION"))))
                .andExpect(status().isAccepted()).andExpect(MATCHES_SPEC)
                .andReturn().getResponse().getContentAsString();
        String albumId = objectMapper.readTree(createdJson).at("/data/id").asText();

        // Poll until READY so sections and export contract are validated too
        long deadline = System.currentTimeMillis() + 8_000;
        while (System.currentTimeMillis() < deadline) {
            String resp = mvc.perform(get("/v1/albums/" + albumId)
                            .header("Authorization", "Bearer " + accessToken))
                    .andExpect(status().isOk()).andExpect(MATCHES_SPEC)
                    .andReturn().getResponse().getContentAsString();
            if ("READY".equals(objectMapper.readTree(resp).at("/data/status").asText())) {
                break;
            }
            Thread.sleep(50);
        }

        // GET /v1/albums -> 200
        mvc.perform(get("/v1/albums").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);

        // PATCH title-only -> 200
        mvc.perform(patch("/v1/albums/" + albumId)
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Updated Contract Album\"}"))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);

        // POST /v1/albums/{albumId}/exports -> 202
        String expResp = mvc.perform(post("/v1/albums/" + albumId + "/exports")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Idempotency-Key", "alb-exp-contract-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"format\":\"PDF\"}"))
                .andExpect(status().isAccepted()).andExpect(MATCHES_SPEC)
                .andReturn().getResponse().getContentAsString();
        String exportId = objectMapper.readTree(expResp).at("/data/id").asText();

        // GET /v1/exports/{exportId} -> 200
        mvc.perform(get("/v1/exports/" + exportId).header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);

        // PATCH layout -> 202
        mvc.perform(patch("/v1/albums/" + albumId)
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"layout\":\"POSTCARD\"}"))
                .andExpect(status().isAccepted()).andExpect(MATCHES_SPEC);

        // Wait briefly if recomposing finishes before DELETE
        long deleteDeadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deleteDeadline) {
            String resp = mvc.perform(get("/v1/albums/" + albumId)
                            .header("Authorization", "Bearer " + accessToken))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            if (!"PROCESSING".equals(objectMapper.readTree(resp).at("/data/status").asText())) {
                break;
            }
            Thread.sleep(50);
        }

        // DELETE /v1/albums/{albumId} -> 204
        mvc.perform(delete("/v1/albums/" + albumId).header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNoContent()).andExpect(MATCHES_SPEC);
    }
}
