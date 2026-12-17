package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import vn.edu.usth.hanoilens.modules.ai.adapter.AiRuntimeClient;
import vn.edu.usth.hanoilens.modules.ai.adapter.AiRuntimeClient.GroundedAnswer;
import vn.edu.usth.hanoilens.modules.ai.adapter.AiRuntimeClient.GroundedRequest;
import vn.edu.usth.hanoilens.modules.ai.adapter.AiRuntimeClient.Source;
import vn.edu.usth.hanoilens.shared.ApiException;

/** POST /v1/ai/qa: scope rules, error mapping and the retrieval hand-off, with the AI runtime mocked. */
class AiQaTest extends IntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @MockBean AiRuntimeClient runtime;

    UUID destinationId;
    UUID lockedLandmarkId;
    UUID generalChunkId;
    UUID lockedChunkId;

    @BeforeEach
    void seed() {
        destinationId = UUID.randomUUID();
        lockedLandmarkId = UUID.randomUUID();
        generalChunkId = UUID.randomUUID();
        lockedChunkId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured, best_time, estimated_minutes)
                VALUES (?, ?, ?, 'Đống Đa', 'CIRCLE', 21.46, 105.41, 250, 'PUBLISHED',
                        'A historic complex.', 'CENTRAL', false, 'MORNING', 60)
                """, destinationId, "qa-" + destinationId, "QA test heritage " + destinationId);
        jdbc.update("INSERT INTO landmarks (id, destination_id, name, is_checkpoint) VALUES (?, ?, 'Khuê Văn Các', true)",
                lockedLandmarkId, destinationId);
        insertChunk(generalChunkId, null, "General history of the heritage.", "Official source A");
        insertChunk(lockedChunkId, lockedLandmarkId, "Secret details about the locked landmark.", "Official source B");

        when(runtime.embed(any())).thenReturn(unitVector());
        when(runtime.answer(any())).thenReturn(new GroundedAnswer("Văn Miếu được xây năm 1070.", true,
                List.of(new Source("Official source A", "https://official.example/a"))));
    }

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(post("/v1/ai/qa").contentType(MediaType.APPLICATION_JSON).content(body(null)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void answersFromGeneralChunksAndNeverRetrievesLockedLandmarks() throws Exception {
        mvc.perform(post("/v1/ai/qa").header("Authorization", "Bearer " + newUserToken())
                        .contentType(MediaType.APPLICATION_JSON).content(body(null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer").value("Văn Miếu được xây năm 1070."))
                .andExpect(jsonPath("$.data.sources[0].title").value("Official source A"))
                .andExpect(jsonPath("$.data.isAiGenerated").value(true))
                .andExpect(jsonPath("$.data.generatedAt").isNotEmpty());

        ArgumentCaptor<GroundedRequest> sent = ArgumentCaptor.forClass(GroundedRequest.class);
        verify(runtime).answer(sent.capture());
        assertThat(sent.getValue().locale()).isEqualTo("vi");
        assertThat(sent.getValue().evidence()).extracting(AiRuntimeClient.Evidence::chunkId)
                .contains(generalChunkId.toString())
                .doesNotContain(lockedChunkId.toString());
    }

    @Test
    void lockedLandmarkFocusIsRejected() throws Exception {
        mvc.perform(post("/v1/ai/qa").header("Authorization", "Bearer " + newUserToken())
                        .contentType(MediaType.APPLICATION_JSON).content(body(lockedLandmarkId.toString())))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("LANDMARK_LOCKED"));
    }

    @Test
    void landmarkUnlockedOnAnEarlierVisitCanBeFocused() throws Exception {
        String token = newUserToken();
        String claims = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        UUID userId = UUID.fromString(json.readTree(claims).get("sub").asText());
        UUID visitId = UUID.randomUUID();
        jdbc.update("INSERT INTO visits (id, user_id, destination_id, status, ended_at, location_precision) "
                        + "VALUES (?, ?, ?, 'ENDED', now(), 'NONE')",
                visitId, userId, destinationId);
        jdbc.update("INSERT INTO visit_landmarks (visit_id, landmark_id) VALUES (?, ?)", visitId, lockedLandmarkId);

        mvc.perform(post("/v1/ai/qa").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body(lockedLandmarkId.toString())))
                .andExpect(status().isOk());

        ArgumentCaptor<GroundedRequest> sent = ArgumentCaptor.forClass(GroundedRequest.class);
        verify(runtime).answer(sent.capture());
        assertThat(sent.getValue().evidence()).extracting(AiRuntimeClient.Evidence::chunkId)
                .contains(lockedChunkId.toString());
    }

    @Test
    void unknownDestinationIsNotFound() throws Exception {
        mvc.perform(post("/v1/ai/qa").header("Authorization", "Bearer " + newUserToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationId\":\"" + UUID.randomUUID() + "\",\"question\":\"Hi?\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void blankQuestionIsUnprocessable() throws Exception {
        mvc.perform(post("/v1/ai/qa").header("Authorization", "Bearer " + newUserToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationId\":\"" + destinationId + "\",\"question\":\"   \"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void runtimeDownIsServiceUnavailable() throws Exception {
        when(runtime.embed(any())).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "down"));
        mvc.perform(post("/v1/ai/qa").header("Authorization", "Bearer " + newUserToken())
                        .contentType(MediaType.APPLICATION_JSON).content(body(null)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("AI_UNAVAILABLE"));
    }

    // ---- helpers -----------------------------------------------------------------------------------

    private String body(String landmarkId) {
        return "{\"destinationId\":\"" + destinationId + "\","
                + (landmarkId == null ? "" : "\"landmarkId\":\"" + landmarkId + "\",")
                + "\"question\":\"Văn Miếu được xây khi nào?\",\"locale\":\"vi-VN\"}";
    }

    private void insertChunk(UUID id, UUID landmarkId, String content, String sourceTitle) {
        jdbc.update("""
                INSERT INTO knowledge_chunks (id, destination_id, landmark_id, content, embedding, source_title, source_url)
                VALUES (?, ?, ?, ?, ?::vector, ?, 'https://official.example/x')
                """, id, destinationId, landmarkId, content, vectorLiteral(unitVector()), sourceTitle);
    }

    private static float[] unitVector() {
        float[] v = new float[768];
        v[0] = 1f;
        return v;
    }

    private static String vectorLiteral(float[] v) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < v.length; i++) {
            sb.append(i == 0 ? "" : ",").append(v[i]);
        }
        return sb.append("]").toString();
    }

    private String newUserToken() throws Exception {
        String email = "qa-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/v1/auth/register").with(freshClient()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"displayName\":\"Asker\",\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isCreated());
        String body = mvc.perform(post("/v1/auth/login").with(freshClient()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).at("/data/accessToken").asText();
    }
}
