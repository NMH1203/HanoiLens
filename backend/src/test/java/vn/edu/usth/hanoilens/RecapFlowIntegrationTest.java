package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.RagAnswerResult;
import vn.edu.usth.hanoilens.modules.media.MediaApi.VisitPhotoRef;
import vn.edu.usth.hanoilens.modules.media.PhotoReady;
import vn.edu.usth.hanoilens.modules.recap.service.RecapComposer;
import vn.edu.usth.hanoilens.modules.recap.service.RecapOnVisitEnded;
import vn.edu.usth.hanoilens.modules.recap.service.RecapProcessingStateService;
import vn.edu.usth.hanoilens.modules.recap.service.RecapRecoveryService;
import vn.edu.usth.hanoilens.shared.AiGatewayException;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * End-to-end integration tests for Task T39 (Auto Journey Album / Recap):
 * <ul>
 *   <li>Visit end with {@code autoJourneyAlbum = true} creates a {@code PENDING} recap immediately
 *       and asynchronously transitions it to {@code READY} with signed preview URLs.</li>
 *   <li>Visit end with {@code autoJourneyAlbum = false} ends the visit cleanly without creating a recap.</li>
 *   <li>Async recap generation failure marks {@code recaps.status = FAILED} without mutating or rolling back {@code visits}.</li>
 *   <li>Recap list pagination, metadata/photo selection PATCH, and idempotent regenerate flow.</li>
 * </ul>
 */
class RecapFlowIntegrationTest extends IntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired RecapRecoveryService recapRecoveryService;
    @Autowired RecapProcessingStateService recapStateService;
    @Autowired ApplicationEventPublisher events;

    @SpyBean RecapComposer recapComposer;
    @SpyBean RecapOnVisitEnded recapOnVisitEnded;
    @SpyBean RagInferenceClient ragInferenceClient;

    private UUID destinationId;
    /** Unique per test and never containing "Văn Miếu" (with area=NULL) so rows left in the shared DB cannot crowd seeded heritage searches. */
    private String destinationName;

    @BeforeEach
    void setUp() {
        destinationId = Ids.newId();
        destinationName = "Recap test heritage " + destinationId;
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, is_featured)
                VALUES (?, ?, ?, 'Đống Đa', 'CIRCLE', 21.028511, 105.835536, 250, 'PUBLISHED',
                        'Recap test site.', true)
                """, destinationId, "rcp-t39-" + destinationId, destinationName);
    }

    @AfterEach
    void tearDown() {
        reset(recapComposer);
        reset(recapOnVisitEnded);
        reset(ragInferenceClient);
    }

    @Test
    @DisplayName("T39: Ending a visit with autoJourneyAlbum=true creates PENDING recap and completes async to READY")
    void endVisit_withAutoJourneyAlbumTrue_createsPendingRecapAndCompletesAsyncToReady() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId);

        Instant base = Instant.now().minusSeconds(120);
        UUID p1 = insertReadyPhoto(owner.userId(), visitId, destinationId, base.plusSeconds(10));
        UUID p2 = insertReadyPhoto(owner.userId(), visitId, destinationId, base.plusSeconds(20));
        UUID p3 = insertReadyPhoto(owner.userId(), visitId, destinationId, base.plusSeconds(30));

        String rawOriginalKey = "photos/" + owner.userId() + "/2026/12/orig-" + p1 + ".jpg";

        String endResp = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "end-t39-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Quiet morning walk.\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.visit.status").value("ENDED"))
                .andExpect(jsonPath("$.data.recap.status").value("PENDING"))
                .andExpect(jsonPath("$.data.recap.id").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        String recapId = json.readTree(endResp).at("/data/recap/id").asText();

        JsonNode readyRecap = pollRecapUntilTerminal(owner.token(), recapId);
        assertThat(readyRecap.get("status").asText()).isEqualTo("READY");
        assertThat(readyRecap.get("type").asText()).isEqualTo("DESTINATION");
        assertThat(readyRecap.at("/destination/id").asText()).isEqualTo(destinationId.toString());
        assertThat(readyRecap.at("/destination/name").asText()).isEqualTo(destinationName);
        assertThat(readyRecap.get("summary").asText())
                .contains(destinationName)
                .contains("3 photos")
                .contains("Quiet morning walk.");
        assertThat(readyRecap.get("readyAt").asText()).isNotBlank();
        assertThat(readyRecap.get("photoCount").asInt()).isEqualTo(3);

        JsonNode photos = readyRecap.get("photos");
        assertThat(photos.size()).isEqualTo(3);
        assertThat(photos.get(0).get("photoId").asText()).isEqualTo(p1.toString());
        assertThat(photos.get(0).get("position").asInt()).isEqualTo(1);
        assertThat(photos.get(1).get("photoId").asText()).isEqualTo(p2.toString());
        assertThat(photos.get(2).get("photoId").asText()).isEqualTo(p3.toString());

        String serialized = readyRecap.toString();
        assertThat(serialized).doesNotContain("s3://").doesNotContain(rawOriginalKey);
        for (JsonNode photoNode : photos) {
            String url = photoNode.get("imageUrl").asText();
            assertThat(url).startsWith("http").contains("X-Amz-Signature=");
        }

        // GET /v1/recaps with type=DESTINATION and status=READY lists the recap
        mvc.perform(get("/v1/recaps")
                        .param("type", "DESTINATION")
                        .param("status", "READY")
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(recapId))
                .andExpect(jsonPath("$.data[0].type").value("DESTINATION"))
                .andExpect(jsonPath("$.data[0].status").value("READY"));
    }

    @Test
    @DisplayName("T39: Ending a visit with autoJourneyAlbum=false ends visit cleanly and creates no recap")
    void endVisit_withAutoJourneyAlbumFalse_endsVisitWithoutCreatingRecap() throws Exception {
        UserSession owner = registerAndLogin();

        // Disable automatic journey album in profile preferences
        mvc.perform(patch("/v1/me")
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"autoJourneyAlbum\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.autoJourneyAlbum").value(false));

        UUID visitId = insertActiveVisit(owner.userId(), destinationId);
        insertReadyPhoto(owner.userId(), visitId, destinationId, Instant.now());

        String endResp = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "end-no-album-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.visit.status").value("ENDED"))
                .andReturn().getResponse().getContentAsString();

        JsonNode recapNode = json.readTree(endResp).at("/data/recap");
        assertThat(recapNode.isNull()).isTrue();

        Integer recapCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM recaps WHERE visit_id = ?", Integer.class, visitId);
        assertThat(recapCount).isZero();
    }

    @Test
    @DisplayName("T39: Async recap generation failure marks recap FAILED while keeping the ended visit intact")
    void recapGenerationFailure_marksRecapFailedWithoutMutatingEndedVisit() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId);
        insertReadyPhoto(owner.userId(), visitId, destinationId, Instant.now());

        doThrow(new RuntimeException("Simulated recap composition failure"))
                .when(recapComposer).compose(any(), any(), any(), any());

        String endResp = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "end-fail-recap-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.visit.status").value("ENDED"))
                .andExpect(jsonPath("$.data.recap.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();

        String recapId = json.readTree(endResp).at("/data/recap/id").asText();

        JsonNode failedRecap = pollRecapUntilTerminal(owner.token(), recapId);
        assertThat(failedRecap.get("status").asText()).isEqualTo("FAILED");
        assertThat(failedRecap.get("errorCode").asText()).isEqualTo("RECAP_GENERATION_FAILED");
        assertThat(failedRecap.has("readyAt")).isFalse();

        // Visit must remain ENDED both via API and in DB
        mvc.perform(get("/v1/visits/" + visitId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ENDED"));

        String dbVisitStatus = jdbc.queryForObject(
                "SELECT status FROM visits WHERE id = ?", String.class, visitId);
        assertThat(dbVisitStatus).isEqualTo("ENDED");
    }

    @Test
    @DisplayName("T39: PATCH /v1/recaps/{id} edits title/note/photoIds, enforces ownership and minProperties")
    void updateRecap_updatesMetadataAndPhotoSelectionAndEnforcesOwnership() throws Exception {
        UserSession owner = registerAndLogin();
        UserSession otherUser = registerAndLogin();

        UUID visitId = insertActiveVisit(owner.userId(), destinationId);
        UUID p1 = insertReadyPhoto(owner.userId(), visitId, destinationId, Instant.now().minusSeconds(20));
        UUID p2 = insertReadyPhoto(owner.userId(), visitId, destinationId, Instant.now().minusSeconds(10));

        UUID otherVisitId = insertActiveVisit(otherUser.userId(), destinationId);
        UUID foreignPhoto = insertReadyPhoto(otherUser.userId(), otherVisitId, destinationId, Instant.now());

        String endResp = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "end-patch-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String recapId = json.readTree(endResp).at("/data/recap/id").asText();
        assertThat(pollRecapUntilTerminal(owner.token(), recapId).get("status").asText()).isEqualTo("READY");

        // Update title, note, and reverse photo order
        mvc.perform(patch("/v1/recaps/" + recapId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "  Autumn at Van Mieu  ",
                                  "note": "  Golden hour memories  ",
                                  "photoIds": ["%s", "%s"]
                                }
                                """.formatted(p2, p1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("Autumn at Van Mieu"))
                .andExpect(jsonPath("$.data.note").value("Golden hour memories"))
                .andExpect(jsonPath("$.data.photoCount").value(2))
                .andExpect(jsonPath("$.data.photos[0].photoId").value(p2.toString()))
                .andExpect(jsonPath("$.data.photos[0].position").value(1))
                .andExpect(jsonPath("$.data.photos[1].photoId").value(p1.toString()))
                .andExpect(jsonPath("$.data.photos[1].position").value(2));

        // Empty PATCH {} rejected with 422
        mvc.perform(patch("/v1/recaps/" + recapId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // Attempting to include another user's photoId returns 404 (BOLA)
        mvc.perform(patch("/v1/recaps/" + recapId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoIds\":[\"" + foreignPhoto + "\"]}"))
                .andExpect(status().isNotFound());

        // Attempting to include an owned photo that is not yet READY returns 422
        UUID processingPhoto = Ids.newId();
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status)
                VALUES (?, ?, ?, ?, ?, now(), 'DESTINATION', 'PROCESSING')
                """, processingPhoto, owner.userId(), visitId, destinationId,
                "s3://hanoilens-media/photos/" + owner.userId() + "/2026/12/proc-" + processingPhoto + ".jpg");
        mvc.perform(patch("/v1/recaps/" + recapId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoIds\":[\"" + processingPhoto + "\"]}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // Attempting to include an owned READY photo from a different visit returns 422
        UUID secondVisitId = insertActiveVisit(owner.userId(), destinationId);
        UUID otherVisitPhoto = insertReadyPhoto(owner.userId(), secondVisitId, destinationId, Instant.now());
        mvc.perform(patch("/v1/recaps/" + recapId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoIds\":[\"" + otherVisitPhoto + "\"]}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("T39: POST /v1/recaps/{id}/regenerate rejects MONTHLY recaps with 409 without corrupting READY status")
    void regenerateRecap_rejectsMonthlyRecapWithoutCorruptingStatus() throws Exception {
        UserSession owner = registerAndLogin();
        UUID monthlyRecapId = Ids.newId();
        jdbc.update("""
                INSERT INTO recaps (id, user_id, visit_id, recap_type, monthly_period, summary_text,
                                    generated_at, status, created_at)
                VALUES (?, ?, NULL, 'MONTHLY', DATE '2026-12-01', 'December monthly recap.', now(), 'READY', now())
                """, monthlyRecapId, owner.userId());

        mvc.perform(post("/v1/recaps/" + monthlyRecapId + "/regenerate")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "regen-monthly-" + UUID.randomUUID()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("RECAP_REGENERATE_UNSUPPORTED"));

        mvc.perform(get("/v1/recaps/" + monthlyRecapId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.type").value("MONTHLY"))
                .andExpect(jsonPath("$.data.status").value("READY"));
    }

    @Test
    @DisplayName("T39: PATCH /v1/recaps/{id} rejects edits while PENDING or PROCESSING with 409 RECAP_GENERATION_IN_PROGRESS")
    void updateRecap_whilePendingOrProcessing_rejectedWith409() throws Exception {
        UserSession owner = registerAndLogin();

        for (String inProgressStatus : new String[] {"PENDING", "PROCESSING"}) {
            UUID visitId = insertEndedVisit(owner.userId(), destinationId);
            UUID recapId = Ids.newId();
            jdbc.update("""
                    INSERT INTO recaps (id, user_id, visit_id, recap_type, status, created_at)
                    VALUES (?, ?, ?, 'JOURNEY', ?, now())
                    """, recapId, owner.userId(), visitId, inProgressStatus);

            mvc.perform(patch("/v1/recaps/" + recapId)
                            .header("Authorization", "Bearer " + owner.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"Too early\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("RECAP_GENERATION_IN_PROGRESS"));
        }
    }

    @Test
    @DisplayName("T39 (F1): Failed initial PENDING insert keeps visit ENDED and RecapRecoveryService recreates recap without duplicates")
    void pendingRecapInsertFailure_doesNotRollBackEndedVisitAndIsRecoveredWithoutDuplicates() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId);
        UUID p1 = insertReadyPhoto(owner.userId(), visitId, destinationId, Instant.now().minusSeconds(60));

        doAnswer(invocation -> {
            // PostgreSQL aborts the current transaction until the savepoint is rolled back.
            jdbc.execute("SELECT 1 / 0");
            return null;
        }).when(recapOnVisitEnded).insertPendingRecap(any());

        mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "end-pending-fail-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.visit.status").value("ENDED"))
                .andExpect(jsonPath("$.data.recap").doesNotExist());

        String dbVisitStatus = jdbc.queryForObject(
                "SELECT status FROM visits WHERE id = ?", String.class, visitId);
        assertThat(dbVisitStatus).isEqualTo("ENDED");

        Boolean autoRecapPending = jdbc.queryForObject(
                "SELECT auto_recap_pending FROM visits WHERE id = ?", Boolean.class, visitId);
        assertThat(autoRecapPending).isTrue();

        Integer recapCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM recaps WHERE visit_id = ?", Integer.class, visitId);
        assertThat(recapCount).isZero();

        // Recovery creates the missing journey recap idempotently and clears visits.auto_recap_pending
        reset(recapOnVisitEnded);
        int dispatched = recapRecoveryService.recoverInterruptedRecaps(Duration.ofMinutes(2));
        assertThat(dispatched).isGreaterThanOrEqualTo(1);

        UUID recoveredId = jdbc.queryForObject(
                "SELECT id FROM recaps WHERE visit_id = ?", UUID.class, visitId);
        assertThat(recoveredId).isNotNull();

        JsonNode readyRecap = pollRecapUntilTerminal(owner.token(), recoveredId.toString());
        assertThat(readyRecap.get("status").asText()).isEqualTo("READY");
        assertThat(readyRecap.get("photoCount").asInt()).isEqualTo(1);
        assertThat(readyRecap.at("/photos/0/photoId").asText()).isEqualTo(p1.toString());

        Boolean pendingAfterRecovery = jdbc.queryForObject(
                "SELECT auto_recap_pending FROM visits WHERE id = ?", Boolean.class, visitId);
        assertThat(pendingAfterRecovery).isFalse();

        // Re-running recovery must never create duplicate recaps for the same visit
        recapRecoveryService.recoverInterruptedRecaps(Duration.ofMinutes(2));
        Integer finalCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM recaps WHERE visit_id = ?", Integer.class, visitId);
        assertThat(finalCount).isEqualTo(1);
    }

    @Test
    @DisplayName("T39: A reclaimed worker cannot overwrite the current recap claim")
    void reclaimedWorker_cannotChangeCurrentClaim() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertEndedVisit(owner.userId(), destinationId);
        UUID recapId = Ids.newId();
        jdbc.update("""
                INSERT INTO recaps (id, user_id, visit_id, recap_type, status, created_at)
                VALUES (?, ?, ?, 'JOURNEY', 'PENDING', now())
                """, recapId, owner.userId(), visitId);
        UUID oldToken = UUID.randomUUID();
        UUID newToken = UUID.randomUUID();
        assertThat(recapStateService.markProcessingIfPending(recapId, oldToken)).isTrue();
        assertThat(recapStateService.reclaimProcessingToPending(recapId, Instant.now().plusSeconds(1))).isTrue();
        assertThat(recapStateService.markProcessingIfPending(recapId, newToken)).isTrue();

        recapStateService.markReady(recapId, oldToken, "Stale summary", List.of(), Instant.now());
        recapStateService.markFailed(recapId, oldToken, "STALE_FAILURE");
        assertThat(jdbc.queryForObject("SELECT status FROM recaps WHERE id = ?", String.class, recapId))
                .isEqualTo("PROCESSING");
        recapStateService.markReady(recapId, newToken, "Current summary", List.of(), Instant.now());
        assertThat(jdbc.queryForObject("SELECT summary_text FROM recaps WHERE id = ?", String.class, recapId))
                .isEqualTo("Current summary");
    }

    @Test
    @DisplayName("T39: Automatic selection preserves capture order and skips landmark bursts")
    void automaticSelection_spreadsPhotosAndSkipsBurstDuplicates() {
        List<VisitPhotoRef> photos = new ArrayList<>();
        UUID landmark = UUID.randomUUID();
        Instant start = Instant.now().minusSeconds(300);
        for (int i = 0; i < 20; i++) {
            photos.add(new VisitPhotoRef(UUID.randomUUID(), start.plusSeconds(i * 10L), landmark));
        }
        UUID burstId = UUID.randomUUID();
        photos.add(1, new VisitPhotoRef(burstId, start.plusSeconds(1), landmark));

        List<UUID> selected = recapComposer.compose(null, "Hanoi", photos).selectedPhotoIds();
        assertThat(selected).hasSize(RecapComposer.MAX_AUTO_PHOTOS).doesNotContain(burstId);
        List<UUID> captureOrder = photos.stream().map(VisitPhotoRef::id).filter(selected::contains).toList();
        assertThat(selected).containsExactlyElementsOf(captureOrder);
    }

    @Test
    @DisplayName("T39 (F2): Automatic selection deduplicates near-identical dHash content and prefers sharpest shots")
    void automaticSelection_deduplicatesNearIdenticalContentAndPrefersSharpestShots() {
        Instant t = Instant.now().minusSeconds(300);
        UUID blurryDup = UUID.randomUUID();
        UUID sharpDup = UUID.randomUUID();
        UUID distinctSharp = UUID.randomUUID();

        // Two near-identical frames (Hamming distance = 1 bit) + one visually distinct frame
        List<VisitPhotoRef> smallSet = List.of(
                new VisitPhotoRef(blurryDup, t, null, 18.5, "0000ffff0000ffff"),
                new VisitPhotoRef(sharpDup, t.plusSeconds(20), null, 820.0, "0000ffff0000fffe"),
                new VisitPhotoRef(distinctSharp, t.plusSeconds(40), null, 450.0, "ffff0000ffff0000")
        );

        List<UUID> selectedSmall = recapComposer.compose(null, "Hanoi", smallSet).selectedPhotoIds();
        assertThat(selectedSmall).containsExactly(sharpDup, distinctSharp);

        // Above cap (>12): sharpest photo wins per landmark
        UUID lm1 = UUID.randomUUID();
        UUID lm1Blurry = UUID.randomUUID();
        UUID lm1Sharp = UUID.randomUUID();
        List<VisitPhotoRef> largeSet = new ArrayList<>();
        largeSet.add(new VisitPhotoRef(lm1Blurry, t, lm1, 12.0, "1111000011110000"));
        largeSet.add(new VisitPhotoRef(lm1Sharp, t.plusSeconds(15), lm1, 950.0, "2222000022220000"));
        for (int i = 0; i < 16; i++) {
            largeSet.add(new VisitPhotoRef(
                    UUID.randomUUID(),
                    t.plusSeconds(30 + i * 20L),
                    null,
                    100.0 + i,
                    String.format("%016x", (i + 1L) * 0x0f0f0f0f0f0f0f0fL)));
        }
        List<UUID> selectedLarge = recapComposer.compose(null, "Hanoi", largeSet).selectedPhotoIds();
        assertThat(selectedLarge).hasSize(RecapComposer.MAX_AUTO_PHOTOS).contains(lm1Sharp);
    }

    @Test
    @DisplayName("T39 (F3): Recap narrative uses grounded Model 2 RAG when available and falls back with cultural events when AI is offline")
    void recapNarrative_usesModel2RagWhenOnlineAndFallsBackWithCulturalEventsWhenOffline() throws Exception {
        UserSession owner = registerAndLogin();

        // Seed 1 APPROVED overlapping cultural event and 1 PENDING_REVIEW event (must be excluded)
        jdbc.update("""
                INSERT INTO cultural_events (id, destination_id, title, description, starts_at, ends_at,
                                             venue_name, source_url, extracted_at, status,
                                             reviewed_by, reviewed_at, published_at)
                VALUES (?, ?, 'Hội chữ Xuân Văn Miếu', 'Calligraphy festival.',
                        now() - interval '2 hours', now() + interval '4 hours',
                        'Văn Miếu', 'https://example.org/spring-calligraphy', now(), 'APPROVED',
                        ?, now(), now())
                """, Ids.newId(), destinationId, owner.userId());
        jdbc.update("""
                INSERT INTO cultural_events (id, destination_id, title, description, starts_at, ends_at,
                                             venue_name, source_url, extracted_at, status)
                VALUES (?, ?, 'Unapproved Draft Event', 'Draft only.',
                        now() - interval '2 hours', now() + interval '4 hours',
                        'Văn Miếu', 'https://example.org/draft-event', now(), 'PENDING_REVIEW')
                """, Ids.newId(), destinationId);

        // Seed 1 verified historical chunk so Model 2 RAG path is exercised
        UUID chunkId = Ids.newId();
        String zeroVec = "[" + "0,".repeat(RagInferenceClient.EMBEDDING_DIMENSION - 1) + "0]";
        jdbc.update("""
                INSERT INTO knowledge_chunks (id, destination_id, landmark_id, content, source_title, source_url, embedding)
                VALUES (?, ?, NULL, 'Văn Miếu được xây dựng năm 1070 dưới triều Lý Thánh Tông.',
                        'Biên niên sử Hà Nội', 'https://example.org/van-mieu', CAST(? AS vector))
                """, chunkId, destinationId, zeroVec);

        // 1) Online & grounded Model 2 RAG narrative
        List<Double> unitVec = java.util.Collections.nCopies(RagInferenceClient.EMBEDDING_DIMENSION, 0.0);
        doReturn(unitVec).when(ragInferenceClient).embedQuestion(any());
        doReturn(new RagAnswerResult(
                "Hành trình tại Văn Miếu - Quốc Tử Giám ghi dấu nét cổ kính từ năm 1070 cùng không khí Hội chữ Xuân.",
                true,
                List.of(chunkId.toString()),
                List.of()))
                .when(ragInferenceClient).generateAnswer(any());

        UUID visitOnline = insertActiveVisit(owner.userId(), destinationId);
        insertReadyPhoto(owner.userId(), visitOnline, destinationId, Instant.now().minusSeconds(30));
        insertReadyPhoto(owner.userId(), visitOnline, destinationId, Instant.now().minusSeconds(20));
        jdbc.update("UPDATE photos SET perceptual_hash = '0000000000000000' WHERE visit_id = ?", visitOnline);

        String onlineEnd = mvc.perform(post("/v1/visits/" + visitOnline + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "end-rag-online-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String onlineRecapId = json.readTree(onlineEnd).at("/data/recap/id").asText();

        JsonNode onlineRecap = pollRecapUntilTerminal(owner.token(), onlineRecapId);
        assertThat(onlineRecap.get("status").asText()).isEqualTo("READY");
        assertThat(onlineRecap.get("photoCount").asInt()).isEqualTo(1);
        verify(ragInferenceClient).embedQuestion(argThat(prompt -> prompt.contains("with 1 photos")));
        assertThat(onlineRecap.get("summary").asText())
                .contains("Hành trình tại Văn Miếu - Quốc Tử Giám")
                .contains("1070");

        // 2) Offline Model 2 RAG -> graceful fallback enriched with APPROVED cultural event only
        reset(ragInferenceClient);
        doThrow(new AiGatewayException("AI runtime offline", 15))
                .when(ragInferenceClient).embedQuestion(any());

        UUID visitOffline = insertActiveVisit(owner.userId(), destinationId);
        insertReadyPhoto(owner.userId(), visitOffline, destinationId, Instant.now().minusSeconds(30));

        String offlineEnd = mvc.perform(post("/v1/visits/" + visitOffline + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "end-rag-offline-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Memorable afternoon.\"}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String offlineRecapId = json.readTree(offlineEnd).at("/data/recap/id").asText();

        JsonNode offlineRecap = pollRecapUntilTerminal(owner.token(), offlineRecapId);
        assertThat(offlineRecap.get("status").asText()).isEqualTo("READY");
        assertThat(offlineRecap.get("summary").asText())
                .contains(destinationName)
                .contains("Hội chữ Xuân Văn Miếu")
                .contains("Memorable afternoon.")
                .doesNotContain("Unapproved Draft Event");
    }

    @Test
    @DisplayName("T39: Photos becoming ready during composition are included in a refreshed recap")
    void photoReadyDuringComposition_refreshesAfterProcessing() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId);
        java.util.concurrent.atomic.AtomicBoolean first = new java.util.concurrent.atomic.AtomicBoolean(true);
        doAnswer(invocation -> {
            if (first.getAndSet(false)) {
                UUID photoId = insertReadyPhoto(owner.userId(), visitId, destinationId, Instant.now());
                // Simulate the PhotoReady handler running while the recap is still PROCESSING.
                assertThat(recapStateService.claimLatePhotoRefresh(
                        owner.userId(), visitId, photoId, Duration.ofHours(1))).isEmpty();
            }
            return invocation.callRealMethod();
        }).when(recapComposer).compose(any(), any(), any(), any());

        String endResp = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "end-race-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String recapId = json.readTree(endResp).at("/data/recap/id").asText();
        assertThat(pollRecapUntilPhotoCount(owner.token(), recapId, 1).get("status").asText()).isEqualTo("READY");
    }

    @Test
    @DisplayName("T39 (F4): Late PhotoReady refreshes unedited READY recap automatically without overwriting user edits")
    void latePhotoReady_refreshesUneditedRecapAndPreservesUserEdits() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId);

        // End visit with 0 ready photos -> recap completes READY with 0 photos
        String endResp = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "end-late-photo-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String recapId = json.readTree(endResp).at("/data/recap/id").asText();
        JsonNode initialRecap = pollRecapUntilTerminal(owner.token(), recapId);
        assertThat(initialRecap.get("status").asText()).isEqualTo("READY");
        assertThat(initialRecap.get("photoCount").asInt()).isZero();

        // Late photo finishes async processing and emits PhotoReady -> unedited recap auto-refreshes
        UUID latePhoto1 = insertReadyPhoto(owner.userId(), visitId, destinationId, Instant.now().minusSeconds(10));
        events.publishEvent(new PhotoReady(latePhoto1, owner.userId(), visitId, Instant.now()));

        JsonNode refreshed = pollRecapUntilPhotoCount(owner.token(), recapId, 1);
        assertThat(refreshed.get("status").asText()).isEqualTo("READY");
        assertThat(refreshed.at("/photos/0/photoId").asText()).isEqualTo(latePhoto1.toString());

        // User customizes the recap via PATCH -> marks user_edited = true
        mvc.perform(patch("/v1/recaps/" + recapId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"My Curated Album\",\"photoIds\":[\"" + latePhoto1 + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("My Curated Album"));

        // Second late photo arrives -> must NOT overwrite user-edited recap automatically
        UUID latePhoto2 = insertReadyPhoto(owner.userId(), visitId, destinationId, Instant.now());
        events.publishEvent(new PhotoReady(latePhoto2, owner.userId(), visitId, Instant.now()));
        Thread.sleep(300);

        String afterSecondLate = mvc.perform(get("/v1/recaps/" + recapId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode curated = json.readTree(afterSecondLate).at("/data");
        assertThat(curated.get("title").asText()).isEqualTo("My Curated Album");
        assertThat(curated.get("photoCount").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("T39: RecapRecoveryService resumes interrupted PENDING and PROCESSING recaps safely to READY")
    void recoveryService_resumesInterruptedPendingAndProcessingRecapsToReady() throws Exception {
        UserSession owner = registerAndLogin();

        UUID visit1 = insertEndedVisit(owner.userId(), destinationId);
        UUID photo1 = insertReadyPhoto(owner.userId(), visit1, destinationId, Instant.now().minusSeconds(600));
        UUID stuckPendingId = Ids.newId();
        jdbc.update("""
                INSERT INTO recaps (id, user_id, visit_id, recap_type, status, created_at)
                VALUES (?, ?, ?, 'JOURNEY', 'PENDING', now() - interval '10 minutes')
                """, stuckPendingId, owner.userId(), visit1);

        UUID visit2 = insertEndedVisit(owner.userId(), destinationId);
        UUID photo2 = insertReadyPhoto(owner.userId(), visit2, destinationId, Instant.now().minusSeconds(600));
        UUID stuckProcessingId = Ids.newId();
        jdbc.update("""
                INSERT INTO recaps (id, user_id, visit_id, recap_type, status, created_at)
                VALUES (?, ?, ?, 'JOURNEY', 'PROCESSING', now() - interval '10 minutes')
                """, stuckProcessingId, owner.userId(), visit2);

        int dispatched = recapRecoveryService.recoverInterruptedRecaps(Duration.ofMinutes(2));
        assertThat(dispatched).isGreaterThanOrEqualTo(2);

        JsonNode recovered1 = pollRecapUntilTerminal(owner.token(), stuckPendingId.toString());
        assertThat(recovered1.get("status").asText()).isEqualTo("READY");
        assertThat(recovered1.at("/photos/0/photoId").asText()).isEqualTo(photo1.toString());

        JsonNode recovered2 = pollRecapUntilTerminal(owner.token(), stuckProcessingId.toString());
        assertThat(recovered2.get("status").asText()).isEqualTo("READY");
        assertThat(recovered2.at("/photos/0/photoId").asText()).isEqualTo(photo2.toString());
    }

    @Test
    @DisplayName("T39: Recap worker waits briefly for in-flight PROCESSING photos so they are included in the album")
    void recapWorker_waitsBrieflyForInFlightProcessingPhotoAndIncludesIt() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId);
        UUID inFlightPhotoId = Ids.newId();
        String originalUri = "s3://hanoilens-media/photos/" + owner.userId() + "/2026/12/orig-" + inFlightPhotoId + ".jpg";
        String thumbUri = "s3://hanoilens-media/photos/" + owner.userId() + "/derived/" + inFlightPhotoId + "/thumb.jpg";
        String previewUri = "s3://hanoilens-media/photos/" + owner.userId() + "/derived/" + inFlightPhotoId + "/preview.jpg";

        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status)
                VALUES (?, ?, ?, ?, ?, now(), 'DESTINATION', 'PROCESSING')
                """, inFlightPhotoId, owner.userId(), visitId, destinationId, originalUri);

        // Simulate T24 photo worker finishing 250ms later while recap worker is waiting
        CompletableFuture.runAsync(() -> {
            try {
                Thread.sleep(250);
                jdbc.update("""
                        UPDATE photos
                           SET processing_status = 'READY',
                               processed_at = now(),
                               thumbnail_asset_url = ?,
                               preview_asset_url = ?
                         WHERE id = ?
                        """, thumbUri, previewUri, inFlightPhotoId);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });

        String endResp = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "end-wait-photo-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String recapId = json.readTree(endResp).at("/data/recap/id").asText();

        JsonNode readyRecap = pollRecapUntilTerminal(owner.token(), recapId);
        assertThat(readyRecap.get("status").asText()).isEqualTo("READY");
        assertThat(readyRecap.get("photoCount").asInt()).isEqualTo(1);
        assertThat(readyRecap.at("/photos/0/photoId").asText()).isEqualTo(inFlightPhotoId.toString());
    }

    @Test
    @DisplayName("T39: Replaying POST /v1/visits/{id}/end with the same Idempotency-Key creates only one recap")
    void endVisit_idempotentReplay_createsSingleRecap() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId);
        String endKey = "end-idem-" + UUID.randomUUID();

        String first = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", endKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        String replay = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", endKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        assertThat(json.readTree(replay)).isEqualTo(json.readTree(first));
        Integer recapCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM recaps WHERE visit_id = ?", Integer.class, visitId);
        assertThat(recapCount).isEqualTo(1);
    }

    @Test
    @DisplayName("T39: POST /v1/recaps/{id}/regenerate requires Idempotency-Key, replays safely, and rebuilds FAILED recap")
    void regenerateRecap_rebuildsFailedRecapIdempotently() throws Exception {
        UserSession owner = registerAndLogin();
        UUID visitId = insertActiveVisit(owner.userId(), destinationId);
        UUID p1 = insertReadyPhoto(owner.userId(), visitId, destinationId, Instant.now());

        doThrow(new RuntimeException("Transient failure"))
                .when(recapComposer).compose(any(), any(), any(), any());

        String endResp = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "end-regen-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String recapId = json.readTree(endResp).at("/data/recap/id").asText();
        assertThat(pollRecapUntilTerminal(owner.token(), recapId).get("status").asText()).isEqualTo("FAILED");

        // Restore composer before regenerating
        reset(recapComposer);

        // Missing Idempotency-Key -> 400
        mvc.perform(post("/v1/recaps/" + recapId + "/regenerate")
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REQUIRED"));

        String regenKey = "regen-" + UUID.randomUUID();
        String first = mvc.perform(post("/v1/recaps/" + recapId + "/regenerate")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", regenKey))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();

        // Replaying with the same Idempotency-Key returns the identical 202 response
        String replay = mvc.perform(post("/v1/recaps/" + recapId + "/regenerate")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", regenKey))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(replay)).isEqualTo(json.readTree(first));

        JsonNode rebuilt = pollRecapUntilTerminal(owner.token(), recapId);
        assertThat(rebuilt.get("status").asText()).isEqualTo("READY");
        assertThat(rebuilt.get("photoCount").asInt()).isEqualTo(1);
        assertThat(rebuilt.at("/photos/0/photoId").asText()).isEqualTo(p1.toString());
    }

    private JsonNode pollRecapUntilTerminal(String token, String recapId) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000L;
        JsonNode latest = null;
        while (System.currentTimeMillis() < deadline) {
            String resp = mvc.perform(get("/v1/recaps/" + recapId)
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
        throw new AssertionError("Recap did not reach READY/FAILED within timeout; last=" + latest);
    }

    private JsonNode pollRecapUntilPhotoCount(String token, String recapId, int expectedCount) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000L;
        JsonNode latest = null;
        while (System.currentTimeMillis() < deadline) {
            String resp = mvc.perform(get("/v1/recaps/" + recapId)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            latest = json.readTree(resp).at("/data");
            if ("READY".equals(latest.get("status").asText())
                    && latest.get("photoCount").asInt() == expectedCount) {
                return latest;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Recap did not reach READY with photoCount=" + expectedCount + "; last=" + latest);
    }

    private record UserSession(UUID userId, String token) {
    }

    private UserSession registerAndLogin() throws Exception {
        String email = "t39-" + UUID.randomUUID() + "@example.com";
        String reg = mvc.perform(post("/v1/auth/register").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"RecapOwner\",\"email\":\"" + email + "\",\"password\":\"correct-horse-battery\"}"))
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

    private UUID insertEndedVisit(UUID userId, UUID dstId) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at, ended_at)
                VALUES (?, ?, ?, 'ENDED', 'DESTINATION', now() - interval '30 minutes', now() - interval '10 minutes')
                """, id, userId, dstId);
        return id;
    }

    private UUID insertReadyPhoto(UUID userId, UUID visitId, UUID dstId, Instant capturedAt) {
        UUID id = Ids.newId();
        String originalUri = "s3://hanoilens-media/photos/" + userId + "/2026/12/orig-" + id + ".jpg";
        String thumbUri = "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/thumb.jpg";
        String previewUri = "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/preview.jpg";
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, ?, 'DESTINATION', 'READY', ?, ?, ?)
                """, id, userId, visitId, dstId, originalUri,
                Timestamp.from(capturedAt), Timestamp.from(capturedAt), thumbUri, previewUri);
        return id;
    }
}
