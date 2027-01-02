package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Destination catalogue, geofence arrival, and the visit lifecycle (T19) against real PostGIS. */
class VisitFlowTest extends IntegrationTestBase {

    // A point with no seeded destinations nearby, so other test classes cannot crowd the nearby results (circle geofence, 250 m)
    private static final double LAT = 21.450000;
    private static final double LNG = 105.400000;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    UUID destinationId;
    /** Unique per test and never containing "Văn Miếu", so rows left in the shared DB cannot crowd the seeded heritage out of other tests' search results. */
    String destinationName;
    UUID checkpointId;
    UUID extraLandmarkId;

    @BeforeEach
    void seed() {
        destinationId = UUID.randomUUID();
        destinationName = "Visit test heritage " + destinationId;
        checkpointId = UUID.randomUUID();
        extraLandmarkId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured, best_time, estimated_minutes)
                VALUES (?, ?, ?, 'Đống Đa', 'CIRCLE', ?, ?, 250, 'PUBLISHED',
                        'A historic complex.', 'CENTRAL', true, 'MORNING', 60)
                """, destinationId, "vm-" + destinationId, destinationName, LAT, LNG);
        jdbc.update("INSERT INTO landmarks (id, destination_id, name, is_checkpoint) VALUES (?, ?, 'Khuê Văn Các', true)",
                checkpointId, destinationId);
        jdbc.update("INSERT INTO landmarks (id, destination_id, name, is_checkpoint) VALUES (?, ?, 'Giếng Thiên Quang', false)",
                extraLandmarkId, destinationId);
    }

    // ---- helpers -----------------------------------------------------------------------------------

    private String newUserToken() throws Exception {
        String email = "v-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/v1/auth/register").with(freshClient()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"displayName\":\"Walker\",\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isCreated());
        String body = mvc.perform(post("/v1/auth/login").with(freshClient()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).at("/data/accessToken").asText();
    }

    private JsonNode arrivalCheck(String token, double lat, double lng, int accuracy) throws Exception {
        String body = mvc.perform(post("/v1/destinations/" + destinationId + "/arrival-checks")
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"position\":{\"latitude\":" + lat + ",\"longitude\":" + lng + "},"
                                + "\"accuracyMeters\":" + accuracy + ",\"observedAt\":\"" + Instant.now() + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("data");
    }

    private ResultActions startVisit(String token, String key, String arrivalCheckId) throws Exception {
        return mvc.perform(post("/v1/visits").header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                .content("{\"destinationId\":\"" + destinationId + "\",\"arrivalCheckId\":\"" + arrivalCheckId
                        + "\",\"locationPrecision\":\"DESTINATION\"}"));
    }

    private String startVisitOk(String token) throws Exception {
        JsonNode check = arrivalCheck(token, LAT, LNG, 10);
        String body = startVisit(token, "start-" + UUID.randomUUID(), check.get("id").asText())
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).at("/data/id").asText();
    }

    private ResultActions command(String token, String visitId, String action) throws Exception {
        return mvc.perform(post("/v1/visits/" + visitId + "/" + action).header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", action + "-" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                .content("{}"));
    }

    private UUID userOf(String visitId) {
        return jdbc.queryForObject("SELECT user_id FROM visits WHERE id = ?::uuid", UUID.class, visitId);
    }

    /** A photo the user took during the visit (media module data, seeded directly for the visit tests). */
    private UUID photoOfVisit(String visitId) {
        UUID photoId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url, captured_at,
                                    location_precision)
                VALUES (?, ?, ?::uuid, ?, 'private/test.jpg', now(), 'DESTINATION')
                """, photoId, userOf(visitId), visitId, destinationId);
        return photoId;
    }

    /** status: MATCHED (the API's RECOGNIZED) or UNKNOWN. */
    private UUID recognition(UUID userId, UUID photoId, UUID landmarkId, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO recognition_results (id, user_id, destination_id, landmark_id, photo_id, confidence,
                                                 result_status)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, userId, destinationId, landmarkId, photoId, "MATCHED".equals(status) ? 0.93 : 0.30, status);
        return id;
    }

    private ResultActions unlock(String token, String visitId, UUID landmarkId, Object recognitionId) throws Exception {
        return mvc.perform(put("/v1/visits/" + visitId + "/landmarks/" + landmarkId)
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"recognitionId\":\"" + recognitionId + "\"}"));
    }

    // ---- catalogue ---------------------------------------------------------------------------------

    @Test
    void publicCatalogueListsOnlyPublishedDestinations() throws Exception {
        UUID draft = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m)
                VALUES (?, ?, 'Draft', 'Ba Đình', 'CIRCLE', 21.03, 105.83, 100)
                """, draft, "draft-" + draft);

        mvc.perform(get("/v1/destinations").param("search", destinationName).param("limit", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + destinationId + "')].landmarkCount").value(2))
                .andExpect(jsonPath("$.data[?(@.id=='" + draft + "')]").isEmpty());
        mvc.perform(get("/v1/destinations/" + draft)).andExpect(status().isNotFound());
        mvc.perform(get("/v1/destinations/not-a-uuid")).andExpect(status().isNotFound());
    }

    @Test
    void nearbyOrdersByDistanceAndRespectsRadius() throws Exception {
        mvc.perform(get("/v1/destinations/nearby").param("latitude", String.valueOf(LAT))
                        .param("longitude", String.valueOf(LNG)).param("radiusMeters", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + destinationId + "')].distanceMeters").value(0));
        // ~11 km north: outside a 1 km radius.
        mvc.perform(get("/v1/destinations/nearby").param("latitude", String.valueOf(LAT + 0.1))
                        .param("longitude", String.valueOf(LNG)).param("radiusMeters", "1000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + destinationId + "')]").isEmpty());
        mvc.perform(get("/v1/destinations/nearby").param("latitude", "95").param("longitude", "0"))
                .andExpect(status().is4xxClientError());
    }

    // ---- arrival -----------------------------------------------------------------------------------

    @Test
    void arrivalStatusFollowsTheGeofence() throws Exception {
        String token = newUserToken();
        JsonNode inside = arrivalCheck(token, LAT, LNG, 10);
        assertThat(inside.get("status").asText()).isEqualTo("INSIDE");
        assertThat(inside.get("canStartVisit").asBoolean()).isTrue();

        // 250 m radius: ~0.0027 deg north is ~300 m from the centre => 50 m outside the edge => NEARBY.
        assertThat(arrivalCheck(token, LAT + 0.0027, LNG, 10).get("status").asText()).isEqualTo("NEARBY");
        assertThat(arrivalCheck(token, LAT + 0.05, LNG, 10).get("status").asText()).isEqualTo("OUTSIDE");
        JsonNode coarse = arrivalCheck(token, LAT, LNG, 500);
        assertThat(coarse.get("status").asText()).isEqualTo("INDETERMINATE");
        assertThat(coarse.get("canStartVisit").asBoolean()).isFalse();

        // Nothing resembling a coordinate was stored for any of these checks.
        Integer coordinateColumns = jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.columns
                 WHERE table_name = 'arrival_checks' AND (column_name LIKE '%lat%' OR column_name LIKE '%lng%')
                """, Integer.class);
        assertThat(coordinateColumns).isZero();
    }

    @Test
    void arrivalCheckRequiresAuthAndSaneTimestamps() throws Exception {
        mvc.perform(post("/v1/destinations/" + destinationId + "/arrival-checks")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        String token = newUserToken();
        mvc.perform(post("/v1/destinations/" + destinationId + "/arrival-checks")
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"position\":{\"latitude\":" + LAT + ",\"longitude\":" + LNG + "},"
                                + "\"accuracyMeters\":10,\"observedAt\":\"2020-01-01T00:00:00Z\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    // ---- visit lifecycle ---------------------------------------------------------------------------

    @Test
    void visitCannotStartWithoutAValidInsideArrivalCheck() throws Exception {
        String token = newUserToken();
        JsonNode outside = arrivalCheck(token, LAT + 0.05, LNG, 10);
        startVisit(token, "k-" + UUID.randomUUID(), outside.get("id").asText())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ARRIVAL_REQUIRED"));
        startVisit(token, "k-" + UUID.randomUUID(), UUID.randomUUID().toString())
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void arrivalCheckIsSingleUseAndOwnerBound() throws Exception {
        String owner = newUserToken();
        String other = newUserToken();
        JsonNode check = arrivalCheck(owner, LAT, LNG, 10);

        startVisit(other, "k-" + UUID.randomUUID(), check.get("id").asText())
                .andExpect(status().isUnprocessableEntity());                      // someone else's proof
        String visitId = json.readTree(startVisit(owner, "k-" + UUID.randomUUID(), check.get("id").asText())
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .at("/data/id").asText();
        command(owner, visitId, "end").andExpect(status().isAccepted());
        startVisit(owner, "k-" + UUID.randomUUID(), check.get("id").asText())      // proof already consumed
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void onlyOneOpenVisitPerUser() throws Exception {
        String token = newUserToken();
        startVisitOk(token);
        JsonNode second = arrivalCheck(token, LAT, LNG, 10);
        startVisit(token, "k-" + UUID.randomUUID(), second.get("id").asText())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACTIVE_VISIT_EXISTS"));
        mvc.perform(get("/v1/visits/active").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    void idempotencyKeyReplaysAndDetectsReuse() throws Exception {
        String token = newUserToken();
        JsonNode check = arrivalCheck(token, LAT, LNG, 10);
        String key = "idem-" + UUID.randomUUID();
        String first = startVisit(token, key, check.get("id").asText()).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String replay = startVisit(token, key, check.get("id").asText()).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(replay)).isEqualTo(json.readTree(first));

        JsonNode other = arrivalCheck(token, LAT, LNG, 10);
        startVisit(token, key, other.get("id").asText()).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"));
        mvc.perform(post("/v1/visits").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationId\":\"" + destinationId + "\",\"arrivalCheckId\":\"" + other.get("id").asText()
                                + "\",\"locationPrecision\":\"DESTINATION\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    }

    @Test
    void legalAndIllegalTransitionsFollowTheStateMachine() throws Exception {
        String token = newUserToken();
        String visitId = startVisitOk(token);

        command(token, visitId, "resume").andExpect(status().isConflict())              // ACTIVE cannot resume
                .andExpect(jsonPath("$.error.code").value("INVALID_VISIT_STATE"));
        command(token, visitId, "pause").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PAUSED"))
                .andExpect(jsonPath("$.data.pausedAt").isNotEmpty());
        command(token, visitId, "pause").andExpect(status().isConflict())               // PAUSED cannot pause
                .andExpect(jsonPath("$.error.code").value("INVALID_VISIT_STATE"));
        command(token, visitId, "resume").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.pausedAt").isEmpty());
    }

    @Test
    void endedVisitIsTerminalAndFreesTheSingleOpenSlot() throws Exception {
        String token = newUserToken();
        String visitId = startVisitOk(token);
        command(token, visitId, "end").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.visit.status").value("ENDED"))
                .andExpect(jsonPath("$.data.recap.status").value("PENDING"));

        for (String action : List.of("pause", "resume", "end")) {
            command(token, visitId, action).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("INVALID_VISIT_STATE"));
        }
        mvc.perform(get("/v1/visits/active").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        startVisitOk(token);                                                             // the slot is free again
    }

    @Test
    void aPausedVisitCanBeEnded() throws Exception {
        String token = newUserToken();
        String visitId = startVisitOk(token);
        command(token, visitId, "pause").andExpect(status().isOk());
        command(token, visitId, "end").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.visit.status").value("ENDED"));
        UUID recapId = jdbc.queryForObject("SELECT id FROM recaps WHERE visit_id = ?::uuid", UUID.class, visitId);
        assertThat(recapId).isNotNull();
    }

    @Test
    void endedAtMustLieBetweenStartAndNow() throws Exception {
        String token = newUserToken();
        String visitId = startVisitOk(token);
        mvc.perform(post("/v1/visits/" + visitId + "/end").header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "end-" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"endedAt\":\"2020-01-01T00:00:00Z\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
        mvc.perform(get("/v1/visits/active").header("Authorization", "Bearer " + token))   // still open
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    void databaseRefusesASecondOpenVisitEvenIfTheServiceCheckIsBypassed() throws Exception {
        String token = newUserToken();
        String visitId = startVisitOk(token);
        UUID userId = jdbc.queryForObject("SELECT user_id FROM visits WHERE id = ?::uuid", UUID.class, visitId);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision)
                VALUES (?, ?, ?, 'PAUSED', 'DESTINATION')
                """, UUID.randomUUID(), userId, destinationId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void listFiltersByStatusAndRejectsUnknownStatuses() throws Exception {
        String token = newUserToken();
        String first = startVisitOk(token);
        command(token, first, "end").andExpect(status().isAccepted());
        String second = startVisitOk(token);

        mvc.perform(get("/v1/visits").param("status", "ENDED").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(first));
        mvc.perform(get("/v1/visits").param("status", "CANCELLED").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("INVALID_STATUS"));
        mvc.perform(get("/v1/visits/active").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.id").value(second));
    }

    @Test
    void visitDetailMatchesTheOpenApiShape() throws Exception {
        String token = newUserToken();
        String visitId = startVisitOk(token);
        UUID rec = recognition(userOf(visitId), photoOfVisit(visitId), checkpointId, "MATCHED");
        unlock(token, visitId, checkpointId, rec).andExpect(status().isCreated());
        mvc.perform(get("/v1/visits/" + visitId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(visitId))
                .andExpect(jsonPath("$.data.destination.id").value(destinationId.toString()))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.unlockedLandmarkCount").value(1))
                .andExpect(jsonPath("$.data.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.data.landmarks[0].landmarkId").value(checkpointId.toString()))
                .andExpect(jsonPath("$.data.landmarks[0].recognitionId").value(rec.toString()))
                .andExpect(jsonPath("$.data.landmarks[0].unlockedAt").isNotEmpty());
    }

    // ---- unlock a landmark (T20) --------------------------------------------------------------------

    @Test
    void aRecognizedPhotoUnlocksTheLandmarkAndRepeatsAreIdempotent() throws Exception {
        String token = newUserToken();
        String visitId = startVisitOk(token);
        UUID rec = recognition(userOf(visitId), photoOfVisit(visitId), checkpointId, "MATCHED");

        unlock(token, visitId, checkpointId, rec).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.landmark.id").value(checkpointId.toString()))
                .andExpect(jsonPath("$.data.landmark.destinationId").value(destinationId.toString()))
                .andExpect(jsonPath("$.data.stampCollected.kind").value("LANDMARK"))       // T38: first unlock = stamp
                .andExpect(jsonPath("$.data.stampCollected.landmarkId").value(checkpointId.toString()));
        unlock(token, visitId, checkpointId, rec).andExpect(status().isOk())            // same record, 200
                .andExpect(jsonPath("$.data.landmark.id").value(checkpointId.toString()))
                .andExpect(jsonPath("$.data.stampCollected").isEmpty());                    // already owned: nothing new

        assertThat(jdbc.queryForObject("SELECT count(*) FROM visit_landmarks WHERE visit_id = ?::uuid",
                Integer.class, visitId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT recognition_id FROM visit_landmarks WHERE visit_id = ?::uuid",
                UUID.class, visitId)).isEqualTo(rec);
    }

    @Test
    void unlockNeedsAConfidentRecognitionOfThatLandmarkOnAPhotoOfThisVisit() throws Exception {
        String token = newUserToken();
        String visitId = startVisitOk(token);
        UUID userId = userOf(visitId);
        UUID photo = photoOfVisit(visitId);

        UUID unknown = recognition(userId, photo, null, "UNKNOWN");                     // low confidence
        UUID wrongLandmark = recognition(userId, photo, extraLandmarkId, "MATCHED");     // another landmark
        for (UUID rec : List.of(unknown, wrongLandmark)) {
            unlock(token, visitId, checkpointId, rec).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("RECOGNITION_REQUIRED"));
        }

        // A recognition from a photo of an EARLIER visit cannot unlock anything in a later one.
        UUID oldRec = recognition(userId, photo, checkpointId, "MATCHED");
        command(token, visitId, "end").andExpect(status().isAccepted());
        String secondVisit = startVisitOk(token);
        unlock(token, secondVisit, checkpointId, oldRec).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("RECOGNITION_REQUIRED"));
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM visit_landmarks
                 WHERE visit_id IN (SELECT id FROM visits WHERE user_id = ?)
                """, Integer.class, userId)).isZero();
    }

    @Test
    void unlockRequiresAnActiveVisit() throws Exception {
        String token = newUserToken();
        String visitId = startVisitOk(token);
        UUID rec = recognition(userOf(visitId), photoOfVisit(visitId), checkpointId, "MATCHED");
        command(token, visitId, "pause").andExpect(status().isOk());
        unlock(token, visitId, checkpointId, rec).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("VISIT_NOT_ACTIVE"));
    }

    @Test
    void landmarkOfAnotherDestinationIsRejected() throws Exception {
        UUID foreignDestination = UUID.randomUUID();
        UUID foreignLandmark = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary)
                VALUES (?, ?, 'Other', 'Ba Đình', 'CIRCLE', 21.03, 105.83, 100, 'PUBLISHED', 's')
                """, foreignDestination, "o-" + foreignDestination);
        jdbc.update("INSERT INTO landmarks (id, destination_id, name, is_checkpoint) VALUES (?, ?, 'X', true)",
                foreignLandmark, foreignDestination);
        String token = newUserToken();
        String visitId = startVisitOk(token);
        UUID rec = recognition(userOf(visitId), photoOfVisit(visitId), checkpointId, "MATCHED");

        unlock(token, visitId, foreignLandmark, rec).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
        unlock(token, visitId, UUID.randomUUID(), rec).andExpect(status().isNotFound());   // no such landmark
    }

    @Test
    void unlockBodyMustCarryARecognitionId() throws Exception {
        String token = newUserToken();
        String visitId = startVisitOk(token);
        mvc.perform(put("/v1/visits/" + visitId + "/landmarks/" + checkpointId)
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().is4xxClientError());
        unlock(token, visitId, checkpointId, "not-a-uuid").andExpect(status().isNotFound());
    }

    // ---- BOLA / IDOR -------------------------------------------------------------------------------

    @Test
    void otherUsersCannotSeeOrChangeAVisit() throws Exception {
        String owner = newUserToken();
        String intruder = newUserToken();
        String visitId = startVisitOk(owner);

        mvc.perform(get("/v1/visits/" + visitId).header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        for (String action : List.of("pause", "resume", "end")) {
            command(intruder, visitId, action).andExpect(status().isNotFound());
        }
        unlock(intruder, visitId, checkpointId, UUID.randomUUID()).andExpect(status().isNotFound());   // not their visit
        mvc.perform(get("/v1/visits").header("Authorization", "Bearer " + intruder))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get("/v1/visits/active").header("Authorization", "Bearer " + intruder))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());

        // Nothing the intruder tried changed the owner's visit.
        mvc.perform(get("/v1/visits/" + visitId).header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.unlockedLandmarkCount").value(0))
                .andExpect(jsonPath("$.data.destination.id").value(destinationId.toString()));
    }

    @Test
    void visitEndpointsRequireAuthentication() throws Exception {
        mvc.perform(get("/v1/visits/active")).andExpect(status().isUnauthorized());
        mvc.perform(get("/v1/visits")).andExpect(status().isUnauthorized());
        mvc.perform(post("/v1/visits/" + UUID.randomUUID() + "/pause").header("Idempotency-Key", "k-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
    }

    @Test
    void anotherUsersRecognitionCannotUnlockMyLandmark() throws Exception {
        String owner = newUserToken();
        String other = newUserToken();
        String ownerVisit = startVisitOk(owner);
        String otherVisit = startVisitOk(other);
        // The other user really recognised the checkpoint on their own photo ...
        UUID theirs = recognition(userOf(otherVisit), photoOfVisit(otherVisit), checkpointId, "MATCHED");

        // ... but the owner cannot spend it: indistinguishable from a recognition that does not exist.
        unlock(owner, ownerVisit, checkpointId, theirs).andExpect(status().isNotFound());
        mvc.perform(get("/v1/visits/" + ownerVisit).header("Authorization", "Bearer " + owner))
                .andExpect(jsonPath("$.data.unlockedLandmarkCount").value(0));
    }

    @Test
    void visitListAndDetailCountOnlyReadyPhotos() throws Exception {
        String token = newUserToken();
        String visitId = startVisitOk(token);
        UUID userId = userOf(visitId);

        // Seed 2 READY photos, 1 FAILED photo, and 1 PENDING photo; only READY counts.
        for (int i = 0; i < 2; i++) {
            jdbc.update("""
                    INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url, captured_at,
                                        location_precision, processing_status, processed_at, thumbnail_asset_url)
                    VALUES (?, ?, ?::uuid, ?, 'private/ready.jpg', now(), 'DESTINATION', 'READY', now(),
                            'private/thumb.jpg')
                    """, UUID.randomUUID(), userId, visitId, destinationId);
        }
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url, captured_at,
                                    location_precision, processing_status)
                VALUES (?, ?, ?::uuid, ?, 'private/failed.jpg', now(), 'DESTINATION', 'FAILED')
                """, UUID.randomUUID(), userId, visitId, destinationId);
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url, captured_at,
                                    location_precision, processing_status)
                VALUES (?, ?, ?::uuid, ?, 'private/pending.jpg', now(), 'DESTINATION', 'PENDING')
                """, UUID.randomUUID(), userId, visitId, destinationId);

        mvc.perform(get("/v1/visits").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(visitId))
                .andExpect(jsonPath("$.data[0].photoCount").value(2));
        mvc.perform(get("/v1/visits/" + visitId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.photoCount").value(2));
    }
}
