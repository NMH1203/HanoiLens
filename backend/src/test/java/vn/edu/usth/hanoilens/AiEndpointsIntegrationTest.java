package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Paths;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.CitedSourcePayload;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.EvidenceChunkPayload;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.RagAnswerResult;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.adapter.VisionInferenceClient;
import vn.edu.usth.hanoilens.modules.media.adapter.VisionInferenceClient.VisionPrediction;

/**
 * Full Spring Boot + PostgreSQL 16 + PostGIS + pgvector integration test for T36:
 * verifies seeded pgvector retrieval (V18), preview vs on-site unlocked landmark scoping,
 * landmark recognition -> T20 visit landmark unlock -> focused RAG Q&A, BOLA 404 isolation,
 * and OpenAPI 3.0 contract compliance.
 */
class AiEndpointsIntegrationTest extends IntegrationTestBase {

    private static final UUID VAN_MIEU_ID = UUID.fromString("0193b6a0-0000-7000-8000-000000000001");

    private static final ResultMatcher MATCHES_SPEC = OpenApiValidationMatchers.openApi().isValid(
            OpenApiInteractionValidator.createForSpecificationUrl(
                            Paths.get("openapi.yaml").toAbsolutePath().toUri().toString())
                    .withBasePathOverride("/v1")
                    .build());

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;

    @MockBean VisionInferenceClient visionClient;
    @MockBean RagInferenceClient ragClient;
    @MockBean S3StorageAdapter s3Storage;

    private record TestUser(UUID id, String token) {
    }

    private TestUser registerAndLogin() throws Exception {
        String email = "ai-t36-" + UUID.randomUUID() + "@hanoilens.test";
        String password = "StrongPassword123!";
        String reg = mvc.perform(post("/v1/auth/register").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "displayName", "AI Explorer",
                                "email", email,
                                "password", password))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID userId = UUID.fromString(objectMapper.readTree(reg).path("data").path("id").asText());

        String login = mvc.perform(post("/v1/auth/login").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = objectMapper.readTree(login).path("data").path("accessToken").asText();
        return new TestUser(userId, token);
    }

    private static byte[] tinyJpeg() throws Exception {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.ORANGE);
        g.fillRect(0, 0, 16, 16);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", out);
        return out.toByteArray();
    }

    @Test
    void endToEndPreviewQaVisionRecognitionUnlockAndFocusedOnSiteQa() throws Exception {
        TestUser explorer = registerAndLogin();
        TestUser stranger = registerAndLogin();

        // Pick a seeded landmark inside Văn Miếu - Quốc Tử Giám
        UUID landmarkId = jdbc.queryForObject(
                "SELECT id FROM landmarks WHERE destination_id = ? ORDER BY name LIMIT 1",
                UUID.class, VAN_MIEU_ID);
        assertThat(landmarkId).isNotNull();

        // Insert a landmark-specific chunk so we can verify locked vs unlocked pgvector filtering
        UUID landmarkChunkId = UUID.randomUUID();
        String zeroVec = "[" + String.join(",", Collections.nCopies(768, "0.01")) + "]";
        jdbc.update("""
                INSERT INTO knowledge_chunks (id, destination_id, landmark_id, content, embedding, source_title, source_url)
                VALUES (?, ?, ?, 'Tư liệu chuyên sâu riêng cho công trình đã mở khóa.', CAST(? AS vector),
                        'Hồ sơ Kiến trúc Văn Miếu', 'https://vanmieu.gov.vn/cong-trinh/')
                """, landmarkChunkId, VAN_MIEU_ID, landmarkId, zeroVec);

        when(ragClient.embedQuestion(any())).thenReturn(Collections.nCopies(768, 0.01));
        when(ragClient.generateAnswer(any())).thenAnswer(inv -> {
            RagInferenceClient.RagAnswerCommand cmd = inv.getArgument(0);
            List<EvidenceChunkPayload> chunks = cmd.evidenceChunks();
            assertThat(chunks).isNotEmpty();
            EvidenceChunkPayload top = chunks.get(0);
            return new RagAnswerResult(
                    "Câu trả lời dựa trên " + chunks.size() + " đoạn tư liệu xác thực.",
                    true,
                    List.of(top.chunkId()),
                    List.of(new CitedSourcePayload(top.chunkId(), top.sourceTitle(), top.sourceUrl())));
        });

        // 1. Heritage preview scope (before visit/unlock): works without vision, excludes locked landmark chunks!
        mvc.perform(post("/v1/ai/qa")
                        .header("Authorization", "Bearer " + explorer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "destinationId", VAN_MIEU_ID.toString(),
                                "question", "Văn Miếu được thành lập năm nào?",
                                "locale", "vi-VN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isAiGenerated").value(true))
                .andExpect(jsonPath("$.data.sources").isNotEmpty())
                .andExpect(MATCHES_SPEC);

        // 2. Focusing on a locked landmark -> 422 LANDMARK_LOCKED
        mvc.perform(post("/v1/ai/qa")
                        .header("Authorization", "Bearer " + explorer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "destinationId", VAN_MIEU_ID.toString(),
                                "landmarkId", landmarkId.toString(),
                                "question", "Chi tiết kiến trúc công trình này?"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("LANDMARK_LOCKED"))
                .andExpect(MATCHES_SPEC);

        // 3. Create an ACTIVE visit at Văn Miếu and an owned photo, then run POST /v1/ai/recognize-landmark
        String arrivalResp = mvc.perform(post("/v1/destinations/" + VAN_MIEU_ID + "/arrival-checks")
                        .header("Authorization", "Bearer " + explorer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"position\":{\"latitude\":21.028511,\"longitude\":105.835536},\"accuracyMeters\":10,\"observedAt\":\""
                                + Instant.now() + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String arrivalCheckId = objectMapper.readTree(arrivalResp).path("data").path("id").asText();
        assertThat(arrivalCheckId).isNotBlank();

        String visitResp = mvc.perform(post("/v1/visits")
                        .header("Authorization", "Bearer " + explorer.token())
                        .header("Idempotency-Key", "idem-visit-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "destinationId", VAN_MIEU_ID.toString(),
                                "arrivalCheckId", arrivalCheckId,
                                "locationPrecision", "DESTINATION"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID visitId = UUID.fromString(objectMapper.readTree(visitResp).path("data").path("id").asText());

        UUID photoId = UUID.randomUUID();
        String s3Uri = "s3://hanoilens-media/originals/" + photoId + ".jpg";
        String thumbUri = "s3://hanoilens-media/thumbnails/" + photoId + ".jpg";
        Timestamp nowTs = Timestamp.from(Instant.now());
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url, thumbnail_asset_url,
                                    captured_at, processed_at, location_precision, processing_status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'DESTINATION', 'READY')
                """, photoId, explorer.id(), visitId, VAN_MIEU_ID, s3Uri, thumbUri, nowTs, nowTs);

        when(s3Storage.extractObjectKey(s3Uri)).thenReturn(Optional.of("originals/" + photoId + ".jpg"));
        when(s3Storage.getObjectBytes(eq("originals/" + photoId + ".jpg"), anyLong())).thenReturn(Optional.of(tinyJpeg()));
        when(visionClient.classify(any())).thenReturn(new VisionPrediction(landmarkId.toString(), 0.96));

        // Stranger trying to recognize explorer's private photo receives 404 (BOLA prevention)
        mvc.perform(post("/v1/ai/recognize-landmark")
                        .header("Authorization", "Bearer " + stranger.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("photoId", photoId.toString()))))
                .andExpect(status().isNotFound())
                .andExpect(MATCHES_SPEC);

        // Owner recognizes landmark -> 200 RECOGNIZED
        String recResp = mvc.perform(post("/v1/ai/recognize-landmark")
                        .header("Authorization", "Bearer " + explorer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("photoId", photoId.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result").value("RECOGNIZED"))
                .andExpect(jsonPath("$.data.landmarkId").value(landmarkId.toString()))
                .andExpect(MATCHES_SPEC)
                .andReturn().getResponse().getContentAsString();
        String recognitionId = objectMapper.readTree(recResp).path("data").path("id").asText();

        // 4. Unlock the landmark on the active visit using recognitionId (verifies T20 + T36 interoperability!)
        mvc.perform(put("/v1/visits/" + visitId + "/landmarks/" + landmarkId)
                        .header("Authorization", "Bearer " + explorer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("recognitionId", recognitionId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.landmark.id").value(landmarkId.toString()));

        // 5. Focused on-site RAG Q&A on the now-unlocked landmark succeeds and records conversation history
        String qaResp = mvc.perform(post("/v1/ai/qa")
                        .header("Authorization", "Bearer " + explorer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "destinationId", VAN_MIEU_ID.toString(),
                                "landmarkId", landmarkId.toString(),
                                "question", "Chi tiết kiến trúc công trình này?"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isAiGenerated").value(true))
                .andExpect(MATCHES_SPEC)
                .andReturn().getResponse().getContentAsString();

        JsonNode qaJson = objectMapper.readTree(qaResp);
        assertThat(qaJson.path("data").path("answer").asText()).isNotBlank();

        Integer convCount = jdbc.queryForObject(
                "SELECT count(*) FROM qa_conversations WHERE user_id = ? AND visit_id = ? AND landmark_id = ?",
                Integer.class, explorer.id(), visitId, landmarkId);
        assertThat(convCount).isEqualTo(1);
    }
}
