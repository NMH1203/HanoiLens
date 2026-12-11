package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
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
 * End-to-end integration tests for media presigned upload session and completion (Task T22).
 * Verifies server key generation, presigned PUT URL, idempotency, and BOLA rejection.
 */
class MediaFlowTest extends IntegrationTestBase {

    private static final String SHA256_BASE64 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @MockBean S3StorageAdapter storageAdapter;

    private UUID destinationId;

    @BeforeEach
    void setUp() {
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
        // Create arrival check directly in DB
        UUID checkId = UUID.randomUUID();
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

    @Test
    @DisplayName("TM-3.1 / TM-3.2: Create upload session, verify presigned URL and complete idempotency")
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

        // 6. Repeated complete request (idempotency): returns original photo without error
        mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + tokenUserA)
                        .header("Idempotency-Key", "comp-repeat-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.id").value(photoId))
                .andExpect(jsonPath("$.data.status").value("PROCESSING"));

        // 7. Poll GET /v1/photos/{id} returns photo with status PROCESSING
        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + tokenUserA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(photoId))
                .andExpect(jsonPath("$.data.status").value("PROCESSING"));

        // 8. BOLA: User B cannot GET User A's photo
        mvc.perform(get("/v1/photos/" + photoId)
                        .header("Authorization", "Bearer " + tokenUserB))
                .andExpect(status().isNotFound());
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
}
