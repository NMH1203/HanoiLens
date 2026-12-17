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
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * T38: the heritage stamp is collected when a visit is created, a landmark stamp when the landmark is unlocked, each
 * only once per user, and GET /me/stamps shows the caller's own collection (never another user's).
 */
class StampFlowTest extends IntegrationTestBase {

    private static final double LAT = 21.028511;
    private static final double LNG = 105.835536;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    UUID destinationId;
    UUID checkpointId;
    UUID extraLandmarkId;
    String destinationName;

    @BeforeEach
    void seed() {
        destinationId = UUID.randomUUID();
        checkpointId = UUID.randomUUID();
        extraLandmarkId = UUID.randomUUID();
        destinationName = "Tem " + destinationId;
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, ?, 'Đống Đa', 'CIRCLE', ?, ?, 250, 'PUBLISHED', 'A complex.', 'CENTRAL', true)
                """, destinationId, "st-" + destinationId, destinationName, LAT, LNG);
        jdbc.update("INSERT INTO landmarks (id, destination_id, name, is_checkpoint) VALUES (?, ?, 'Khuê Văn Các', true)",
                checkpointId, destinationId);
        jdbc.update("INSERT INTO landmarks (id, destination_id, name, is_checkpoint) VALUES (?, ?, 'Giếng Thiên Quang', false)",
                extraLandmarkId, destinationId);
    }

    // ---- helpers -------------------------------------------------------------------------------------

    private String newUserToken() throws Exception {
        String email = "s-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/v1/auth/register").with(freshClient()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"displayName\":\"Collector\",\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isCreated());
        String body = mvc.perform(post("/v1/auth/login").with(freshClient()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).at("/data/accessToken").asText();
    }

    /** Arrival check inside the geofence, then POST /visits. Returns the {@code data} of the 201 response. */
    private JsonNode startVisit(String token) throws Exception {
        String check = mvc.perform(post("/v1/destinations/" + destinationId + "/arrival-checks")
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"position\":{\"latitude\":" + LAT + ",\"longitude\":" + LNG + "},"
                                + "\"accuracyMeters\":10,\"observedAt\":\"" + Instant.now() + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String arrivalCheckId = json.readTree(check).at("/data/id").asText();
        String body = mvc.perform(post("/v1/visits").header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "start-" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationId\":\"" + destinationId + "\",\"arrivalCheckId\":\"" + arrivalCheckId
                                + "\",\"locationPrecision\":\"DESTINATION\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("data");
    }

    private ResultActions end(String token, String visitId) throws Exception {
        return mvc.perform(post("/v1/visits/" + visitId + "/end").header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", "end-" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    private UUID userOf(String visitId) {
        return jdbc.queryForObject("SELECT user_id FROM visits WHERE id = ?::uuid", UUID.class, visitId);
    }

    /** A recognized photo of {@code landmarkId} taken during the visit, as the camera tasks will produce. */
    private UUID recognizedPhoto(String visitId, UUID landmarkId) {
        UUID photoId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url, captured_at, location_precision)
                VALUES (?, ?, ?::uuid, ?, 'private/stamp-test.jpg', now(), 'DESTINATION')
                """, photoId, userOf(visitId), visitId, destinationId);
        UUID recognitionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO recognition_results (id, user_id, destination_id, landmark_id, photo_id, confidence, result_status)
                VALUES (?, ?, ?, ?, ?, 0.93, 'MATCHED')
                """, recognitionId, userOf(visitId), destinationId, landmarkId, photoId);
        return recognitionId;
    }

    private ResultActions unlock(String token, String visitId, UUID landmarkId) throws Exception {
        UUID recognitionId = recognizedPhoto(visitId, landmarkId);
        return mvc.perform(put("/v1/visits/" + visitId + "/landmarks/" + landmarkId)
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"recognitionId\":\"" + recognitionId + "\"}"));
    }

    private JsonNode collection(String token) throws Exception {
        String body = mvc.perform(get("/v1/me/stamps").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("data");
    }

    /** This test's destination within the collection (the database also holds other tests' destinations). */
    private JsonNode group(JsonNode data) {
        for (JsonNode entry : data) {
            if (destinationId.toString().equals(entry.at("/destination/id").asText())) {
                return entry;
            }
        }
        return null;
    }

    private static JsonNode landmarkStamp(JsonNode group, UUID landmarkId) {
        for (JsonNode stamp : group.get("landmarkStamps")) {
            if (landmarkId.toString().equals(stamp.path("landmarkId").asText())) {
                return stamp;
            }
        }
        return null;
    }

    // ---- heritage stamp: collected when a visit is created ---------------------------------------------------

    @Test
    void creatingAVisitCollectsTheHeritageStampOnlyOncePerUser() throws Exception {
        String token = newUserToken();
        JsonNode first = startVisit(token);

        JsonNode stamp = first.get("stampCollected");
        assertThat(stamp.isObject()).isTrue();
        assertThat(stamp.get("kind").asText()).isEqualTo("HERITAGE");
        assertThat(stamp.has("landmarkId")).isFalse();                       // a heritage stamp has no landmark
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_stamps WHERE user_id = ? AND stamp_id = ?::uuid",
                Integer.class, userOf(first.get("id").asText()), stamp.get("id").asText())).isEqualTo(1);

        end(token, first.get("id").asText()).andExpect(status().isAccepted());
        JsonNode second = startVisit(token);                                  // same user, same heritage
        assertThat(second.path("stampCollected").isNull() || second.path("stampCollected").isMissingNode()).isTrue();

        JsonNode otherUsers = startVisit(newUserToken());                     // another user collects it for themselves
        assertThat(otherUsers.at("/stampCollected/id").asText()).isEqualTo(stamp.get("id").asText());
    }

    // ---- landmark stamp: collected when the landmark is unlocked ----------------------------------------------

    @Test
    void unlockingALandmarkCollectsItsStampOnce() throws Exception {
        String token = newUserToken();
        String visitId = startVisit(token).get("id").asText();

        unlock(token, visitId, checkpointId).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.stampCollected.kind").value("LANDMARK"))
                .andExpect(jsonPath("$.data.stampCollected.landmarkId").value(checkpointId.toString()));
        unlock(token, visitId, checkpointId).andExpect(status().isOk())          // repeated: 200 and nothing new
                .andExpect(jsonPath("$.data.stampCollected").isEmpty());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM user_stamps us JOIN stamps s ON s.id = us.stamp_id
                 WHERE us.user_id = ? AND s.landmark_id = ?
                """, Integer.class, userOf(visitId), checkpointId)).isEqualTo(1);
    }

    @Test
    void aLandmarkStampIsNotReissuedInALaterVisit() throws Exception {
        String token = newUserToken();
        String firstVisit = startVisit(token).get("id").asText();
        unlock(token, firstVisit, checkpointId).andExpect(status().isCreated());
        end(token, firstVisit).andExpect(status().isAccepted());

        String secondVisit = startVisit(token).get("id").asText();
        unlock(token, secondVisit, checkpointId).andExpect(status().isCreated())  // a new unlock on the new visit ...
                .andExpect(jsonPath("$.data.stampCollected").isEmpty());          // ... but the stamp is already owned
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_stamps WHERE user_id = ?", Integer.class,
                userOf(secondVisit))).isEqualTo(2);                               // heritage + one landmark, no duplicates
    }

    // ---- GET /me/stamps ----------------------------------------------------------------------------------------

    @Test
    void collectionShowsOnlyTheCallersOwnStamps() throws Exception {
        String owner = newUserToken();
        String visitId = startVisit(owner).get("id").asText();
        unlock(owner, visitId, checkpointId).andExpect(status().isCreated());

        JsonNode mine = group(collection(owner));
        assertThat(mine).isNotNull();
        assertThat(mine.at("/destination/name").asText()).isEqualTo(destinationName);
        assertThat(mine.at("/heritageStamp/collected").asBoolean()).isTrue();
        assertThat(mine.at("/heritageStamp/collectedAt").asText()).isNotEmpty();
        assertThat(mine.get("landmarkStamps")).hasSize(2);
        assertThat(landmarkStamp(mine, checkpointId).get("collected").asBoolean()).isTrue();
        assertThat(landmarkStamp(mine, checkpointId).get("collectedAt").asText()).isNotEmpty();
        assertThat(landmarkStamp(mine, extraLandmarkId).get("collected").asBoolean()).isFalse();
        assertThat(landmarkStamp(mine, extraLandmarkId).has("collectedAt")).isFalse();

        // Another user sees the same catalogue but none of the owner's progress (BOLA: there is no id to substitute).
        JsonNode theirs = group(collection(newUserToken()));
        assertThat(theirs.at("/heritageStamp/collected").asBoolean()).isFalse();
        assertThat(theirs.at("/heritageStamp/id").asText()).isEqualTo(mine.at("/heritageStamp/id").asText());
        for (JsonNode stamp : theirs.get("landmarkStamps")) {
            assertThat(stamp.get("collected").asBoolean()).isFalse();
        }
    }

    @Test
    void collectionIsCreatedOnDemandWithoutDuplicates() throws Exception {
        String token = newUserToken();
        assertThat(group(collection(token))).isNotNull();
        assertThat(group(collection(token))).isNotNull();                       // second call changes nothing
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stamps WHERE destination_id = ?", Integer.class,
                destinationId)).isEqualTo(3);                                    // 1 heritage + 2 landmark stamps
    }

    @Test
    void unpublishedDestinationsHaveNoStamps() throws Exception {
        UUID draft = UUID.randomUUID();
        UUID draftLandmark = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m)
                VALUES (?, ?, 'Nháp', 'Ba Đình', 'CIRCLE', 21.03, 105.83, 100)
                """, draft, "draft-" + draft);
        jdbc.update("INSERT INTO landmarks (id, destination_id, name, is_checkpoint) VALUES (?, ?, 'Cổng', false)",
                draftLandmark, draft);

        for (JsonNode entry : collection(newUserToken())) {
            assertThat(entry.at("/destination/id").asText()).isNotEqualTo(draft.toString());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stamps WHERE destination_id = ?", Integer.class, draft))
                .isZero();
    }

    @Test
    void collectionRequiresLogin() throws Exception {
        mvc.perform(get("/v1/me/stamps")).andExpect(status().isUnauthorized());
    }

    // ---- guarantees of the schema ------------------------------------------------------------------------------

    @Test
    void theDatabaseKeepsOneHeritageStampPerDestinationAndOnePerLandmark() throws Exception {
        collection(newUserToken());                                              // materialises this destination's stamps

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO stamps (id, destination_id, kind, title) VALUES (?, ?, 'HERITAGE', 'dup')",
                UUID.randomUUID(), destinationId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO stamps (id, destination_id, kind, landmark_id, title) VALUES (?, ?, 'LANDMARK', ?, 'dup')",
                UUID.randomUUID(), destinationId, checkpointId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(                                    // a landmark stamp needs its landmark
                "INSERT INTO stamps (id, destination_id, kind, title) VALUES (?, ?, 'LANDMARK', 'orphan')",
                UUID.randomUUID(), destinationId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aUserCannotOwnTheSameStampTwice() throws Exception {
        String token = newUserToken();
        JsonNode visit = startVisit(token);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO user_stamps (user_id, stamp_id, visit_id, awarded_at) VALUES (?, ?::uuid, ?::uuid, now())",
                userOf(visit.get("id").asText()), visit.at("/stampCollected/id").asText(), visit.get("id").asText()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
