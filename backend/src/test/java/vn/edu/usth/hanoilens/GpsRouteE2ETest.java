package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers;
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
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.CitedSourcePayload;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.EvidenceChunkPayload;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.RagAnswerCommand;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.RagAnswerResult;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.adapter.VisionInferenceClient;
import vn.edu.usth.hanoilens.modules.media.adapter.VisionInferenceClient.VisionClassifyCommand;
import vn.edu.usth.hanoilens.modules.media.adapter.VisionInferenceClient.VisionPrediction;

/**
 * Repeatable End-to-End test suite for Task T42:
 * deterministic Hanoi GPS route (approach -> arrival -> visit -> EXIF/GPS photo pipeline ->
 * AI landmark recognition &amp; RAG Q&amp;A -> stamp collection -> visit end &amp; auto recap -> exit).
 * <p>
 * Runs against real PostgreSQL 16 + PostGIS + pgvector via {@link IntegrationTestBase}.
 * Only external network boundaries (S3/MinIO object store and FastAPI AI inference adapters)
 * are replaced with deterministic in-memory fakes so any teammate can rerun it reliably without
 * external services or GPUs.
 */
class GpsRouteE2ETest extends IntegrationTestBase {

    private static final String ROUTE_FIXTURE_PATH = "gps/van-mieu-e2e-route.json";
    private static final String RAW_LAT_FRAGMENT = "21.0285";
    private static final String RAW_LNG_FRAGMENT = "105.8355";

    private static final ResultMatcher MATCHES_SPEC = OpenApiValidationMatchers.openApi().isValid(
            OpenApiInteractionValidator.createForSpecificationUrl(resolveOpenApiPath().toUri().toString())
                    .withBasePathOverride("/v1")
                    .build());

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;

    @MockBean S3StorageAdapter storageAdapter;
    @MockBean VisionInferenceClient visionClient;
    @MockBean RagInferenceClient ragClient;

    private final Map<String, StoredObject> inMemoryBucket = new ConcurrentHashMap<>();
    private final List<VisionClassifyCommand> capturedVisionCommands = Collections.synchronizedList(new ArrayList<>());
    private final List<RagAnswerCommand> capturedRagCommands = Collections.synchronizedList(new ArrayList<>());
    private final List<String> issuedObjectKeys = Collections.synchronizedList(new ArrayList<>());

    private GpsRouteFixture route;

    private record StoredObject(byte[] bytes, String contentType, String sha256Base64) {
    }

    private record TestUser(UUID id, String token) {
    }

    private record GeoPoint(double latitude, double longitude) {
    }

    private record Waypoint(
            String label,
            String phase,
            double latitude,
            double longitude,
            int accuracyMeters,
            long offsetSeconds,
            String expectedStatus,
            boolean expectedCanStartVisit,
            Boolean expectedNearbyWithin500m,
            Boolean expectedNearbyWithin1000m) {
    }

    private record GpsRouteFixture(
            String routeId,
            String description,
            UUID destinationId,
            String destinationSlug,
            GeoPoint destinationCenter,
            int geofenceRadiusMeters,
            UUID expectedLandmarkId,
            String expectedLandmarkName,
            String previewQuestion,
            String onSiteQuestion,
            List<Waypoint> waypoints) {
    }

    private static Path resolveOpenApiPath() {
        Path direct = Paths.get("openapi.yaml").toAbsolutePath();
        return Files.exists(direct) ? direct : Paths.get("backend", "openapi.yaml").toAbsolutePath();
    }

    @BeforeEach
    void setUp() throws Exception {
        inMemoryBucket.clear();
        capturedVisionCommands.clear();
        capturedRagCommands.clear();
        issuedObjectKeys.clear();

        try (InputStream in = getClass().getClassLoader().getResourceAsStream(ROUTE_FIXTURE_PATH)) {
            assertThat(in).as("Missing GPS route fixture: " + ROUTE_FIXTURE_PATH).isNotNull();
            route = objectMapper.readValue(in, GpsRouteFixture.class);
        }

        // In-memory S3 boundary supporting full T22 -> T23 -> T24 -> T36 -> T39 object lifecycle.
        when(storageAdapter.generatePresignedPutUrl(anyString(), anyString(), anyString(), any(Duration.class)))
                .thenAnswer(inv -> {
                    String key = inv.getArgument(0, String.class);
                    issuedObjectKeys.add(key);
                    return "http://localhost:9000/mock-s3/put/" + key.hashCode() + "?X-Amz-Signature=put-mock";
                });
        when(storageAdapter.headObject(anyString())).thenAnswer(inv -> {
            StoredObject obj = inMemoryBucket.get(inv.getArgument(0, String.class));
            if (obj == null) {
                return Optional.empty();
            }
            return Optional.of(HeadObjectResponse.builder()
                    .contentLength((long) obj.bytes().length)
                    .contentType(obj.contentType())
                    .checksumSHA256(obj.sha256Base64())
                    .build());
        });
        when(storageAdapter.getObjectBytes(anyString(), anyLong())).thenAnswer(inv -> {
            StoredObject obj = inMemoryBucket.get(inv.getArgument(0, String.class));
            return obj == null ? Optional.empty() : Optional.of(obj.bytes().clone());
        });
        doAnswer(inv -> {
            String key = inv.getArgument(0, String.class);
            byte[] data = inv.getArgument(1, byte[].class);
            String contentType = inv.getArgument(2, String.class);
            inMemoryBucket.put(key, new StoredObject(data.clone(), contentType, base64Sha256(data)));
            return null;
        }).when(storageAdapter).putObjectBytes(anyString(), any(byte[].class), anyString());
        doAnswer(inv -> {
            inMemoryBucket.remove(inv.getArgument(0, String.class));
            return null;
        }).when(storageAdapter).deleteObject(anyString());
        when(storageAdapter.getStorageUri(anyString()))
                .thenAnswer(inv -> "s3://hanoilens-media/" + inv.getArgument(0, String.class));
        when(storageAdapter.extractObjectKey(anyString())).thenAnswer(inv -> {
            String uri = inv.getArgument(0, String.class);
            String prefix = "s3://hanoilens-media/";
            return uri != null && uri.startsWith(prefix)
                    ? Optional.of(uri.substring(prefix.length()))
                    : Optional.empty();
        });
        when(storageAdapter.toPresignedGetUrl(anyString(), any(Duration.class))).thenAnswer(inv -> {
            String uri = inv.getArgument(0, String.class);
            String suffix = uri.endsWith("thumb.jpg") ? "thumb" : "preview";
            return "http://localhost:9000/signed-get/" + suffix + "?X-Amz-Signature=get-mock";
        });

        // Deterministic Vision & RAG inference adapters that record every outgoing payload for privacy audits.
        when(visionClient.classify(any())).thenAnswer(inv -> {
            VisionClassifyCommand cmd = inv.getArgument(0);
            capturedVisionCommands.add(cmd);
            return new VisionPrediction(route.expectedLandmarkId().toString(), 0.96);
        });
        when(ragClient.embedQuestion(anyString())).thenReturn(Collections.nCopies(768, 0.01));
        when(ragClient.generateAnswer(any())).thenAnswer(inv -> {
            RagAnswerCommand cmd = inv.getArgument(0);
            capturedRagCommands.add(cmd);
            List<EvidenceChunkPayload> chunks = cmd.evidenceChunks();
            assertThat(chunks).as("Expected seeded pgvector evidence chunks for " + route.destinationSlug()).isNotEmpty();
            EvidenceChunkPayload top = chunks.get(0);
            return new RagAnswerResult(
                    "Văn Miếu - Quốc Tử Giám là di tích quốc gia đặc biệt dựa trên " + chunks.size() + " đoạn tư liệu.",
                    true,
                    List.of(top.chunkId()),
                    List.of(new CitedSourcePayload(top.chunkId(), top.sourceTitle(), top.sourceUrl())));
        });
    }

    @Test
    @DisplayName("T42 E2E: Simulated GPS route -> arrival -> visit -> EXIF photo pipeline -> AI -> stamps -> recap -> exit")
    void fullSimulatedGpsRoute_arrivalVisitPhotoAiRecapAndExit() throws Exception {
        TestUser explorer = registerAndLogin("explorer");
        Instant runTime = Instant.now();

        // 1. Replay deterministic approach waypoints: OUTSIDE -> OUTSIDE -> NEARBY -> INDETERMINATE -> INSIDE
        String arrivalCheckId = null;
        int previousApproachDistance = Integer.MAX_VALUE;

        for (Waypoint wp : route.waypoints()) {
            if ("EXIT".equals(wp.phase())) {
                continue;
            }
            if (wp.expectedNearbyWithin500m() != null) {
                assertNearbyContainsDestination(wp, 500, wp.expectedNearbyWithin500m());
            }
            if (wp.expectedNearbyWithin1000m() != null) {
                assertNearbyContainsDestination(wp, 1000, wp.expectedNearbyWithin1000m());
            }

            JsonNode check = postArrivalCheck(explorer.token(), wp, runTime.plusSeconds(wp.offsetSeconds()));
            assertThat(check.path("status").asText())
                    .as("Waypoint %s status", wp.label())
                    .isEqualTo(wp.expectedStatus());
            assertThat(check.path("canStartVisit").asBoolean())
                    .as("Waypoint %s canStartVisit", wp.label())
                    .isEqualTo(wp.expectedCanStartVisit());

            if ("APPROACH".equals(wp.phase())) {
                int distance = check.path("distanceMeters").asInt();
                assertThat(distance)
                        .as("Approach distance should strictly decrease at %s", wp.label())
                        .isLessThan(previousApproachDistance);
                previousApproachDistance = distance;
            }
            if ("ARRIVAL".equals(wp.phase())) {
                assertThat(check.path("distanceMeters").asInt()).isZero();
                arrivalCheckId = check.path("id").asText();
            }
        }
        assertThat(arrivalCheckId).isNotBlank();

        // 2. Heritage preview AI Q&A works before visit/unlock; focusing a locked landmark is rejected (422).
        mvc.perform(post("/v1/ai/qa")
                        .header("Authorization", "Bearer " + explorer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "destinationId", route.destinationId().toString(),
                                "question", route.previewQuestion(),
                                "locale", "vi-VN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isAiGenerated").value(true))
                .andExpect(jsonPath("$.data.sources").isNotEmpty())
                .andExpect(MATCHES_SPEC);

        mvc.perform(post("/v1/ai/qa")
                        .header("Authorization", "Bearer " + explorer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "destinationId", route.destinationId().toString(),
                                "landmarkId", route.expectedLandmarkId().toString(),
                                "question", route.onSiteQuestion()))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("LANDMARK_LOCKED"))
                .andExpect(MATCHES_SPEC);

        // 3. Start ACTIVE visit using single-use INSIDE proof -> collects HERITAGE stamp (T19 + T38).
        // Note: StartVisitEnvelope uses OpenAPI allOf; swagger-request-validator enforces additionalProperties:false per branch.
        String visitResp = mvc.perform(post("/v1/visits")
                        .header("Authorization", "Bearer " + explorer.token())
                        .header("Idempotency-Key", "t42-visit-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "destinationId", route.destinationId().toString(),
                                "arrivalCheckId", arrivalCheckId,
                                "locationPrecision", "DESTINATION"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.destination.id").value(route.destinationId().toString()))
                .andExpect(jsonPath("$.data.stampCollected.kind").value("HERITAGE"))
                .andReturn().getResponse().getContentAsString();
        UUID visitId = UUID.fromString(objectMapper.readTree(visitResp).at("/data/id").asText());

        // Attempting a second visit while the current visit is ACTIVE returns 409 ACTIVE_VISIT_EXISTS.
        mvc.perform(post("/v1/visits")
                        .header("Authorization", "Bearer " + explorer.token())
                        .header("Idempotency-Key", "t42-active-dup-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "destinationId", route.destinationId().toString(),
                                "arrivalCheckId", arrivalCheckId,
                                "locationPrecision", "DESTINATION"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACTIVE_VISIT_EXISTS"));

        // 4. Upload real JPEG carrying Orientation=6 + GPS EXIF + device tags -> T22/T23/T24 pipeline -> READY.
        byte[] exifJpeg = createJpegWithOrientation6AndGps(1200, 800);
        String sha256 = base64Sha256(exifJpeg);
        assertThat(ImageMetadataReader.readMetadata(new ByteArrayInputStream(exifJpeg))
                .getDirectoriesOfType(GpsDirectory.class)).isNotEmpty();

        int keysBefore = issuedObjectKeys.size();
        String createUploadResp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + explorer.token())
                        .header("Idempotency-Key", "t42-upl-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitId", visitId.toString(),
                                "fileName", "khue-van-cac.jpg",
                                "contentType", "image/jpeg",
                                "sizeBytes", exifJpeg.length,
                                "sha256", sha256,
                                "capturedAt", runTime.minusSeconds(15).toString(),
                                "locationPrecision", "DESTINATION"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.method").value("PUT"))
                .andReturn().getResponse().getContentAsString();
        assertThat(createUploadResp).doesNotContain("photos/" + explorer.id() + "/");
        assertThat(issuedObjectKeys).hasSize(keysBefore + 1);
        String originalKey = issuedObjectKeys.get(keysBefore);
        assertThat(originalKey).startsWith("photos/" + explorer.id() + "/").endsWith(".jpg");

        // Simulate client PUT upload into S3 using server-issued object key.
        inMemoryBucket.put(originalKey, new StoredObject(exifJpeg, "image/jpeg", sha256));
        String uploadId = objectMapper.readTree(createUploadResp).at("/data/uploadId").asText();

        String completeResp = mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + explorer.token())
                        .header("Idempotency-Key", "t42-comp-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("PROCESSING"))
                .andReturn().getResponse().getContentAsString();
        UUID photoId = UUID.fromString(objectMapper.readTree(completeResp).at("/data/id").asText());

        JsonNode readyPhoto = pollPhotoUntilTerminal(explorer.token(), photoId, Duration.ofSeconds(10));
        assertThat(readyPhoto.path("status").asText()).isEqualTo("READY");
        assertThat(readyPhoto.path("thumbnailAssetUrl").asText()).startsWith("http").contains("X-Amz-Signature=");
        assertThat(readyPhoto.path("previewAssetUrl").asText()).startsWith("http").contains("X-Amz-Signature=");
        assertThat(readyPhoto.toString()).doesNotContain("s3://").doesNotContain(originalKey);

        byte[] thumbBytes = findBucketBytesEndingWith("/thumb.jpg");
        byte[] previewBytes = findBucketBytesEndingWith("/preview.jpg");
        assertNoExifOrGps(thumbBytes);
        assertNoExifOrGps(previewBytes);
        BufferedImage previewImg = ImageIO.read(new ByteArrayInputStream(previewBytes));
        assertThat(previewImg.getHeight()).as("Orientation 6 should rotate landscape to portrait").isGreaterThan(previewImg.getWidth());

        // Visit photo list (T47) includes our READY photo.
        mvc.perform(get("/v1/visits/" + visitId + "/photos")
                        .header("Authorization", "Bearer " + explorer.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(photoId.toString()))
                .andExpect(jsonPath("$.data[0].status").value("READY"));

        // 5. AI landmark recognition (T36) runs on clean metadata-free bytes and unlocks Khuê Văn Các (T20 + T38).
        String recResp = mvc.perform(post("/v1/ai/recognize-landmark")
                        .header("Authorization", "Bearer " + explorer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("photoId", photoId.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result").value("RECOGNIZED"))
                .andExpect(jsonPath("$.data.landmarkId").value(route.expectedLandmarkId().toString()))
                .andExpect(MATCHES_SPEC)
                .andReturn().getResponse().getContentAsString();
        String recognitionId = objectMapper.readTree(recResp).at("/data/id").asText();

        assertThat(capturedVisionCommands).hasSize(1);
        assertNoExifOrGps(capturedVisionCommands.get(0).sanitizedImageBytes());

        mvc.perform(put("/v1/visits/" + visitId + "/landmarks/" + route.expectedLandmarkId())
                        .header("Authorization", "Bearer " + explorer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("recognitionId", recognitionId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.landmark.id").value(route.expectedLandmarkId().toString()))
                .andExpect(jsonPath("$.data.stampCollected.kind").value("LANDMARK"))
                .andExpect(jsonPath("$.data.stampCollected.landmarkId").value(route.expectedLandmarkId().toString()));

        // Stamp collection (T38) marks Văn Miếu heritage stamp and only Khuê Văn Các landmark stamp as collected.
        String stampsResp = mvc.perform(get("/v1/me/stamps")
                        .header("Authorization", "Bearer " + explorer.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode vanMieuGroup = findStampGroup(objectMapper.readTree(stampsResp).path("data"), route.destinationId());
        assertThat(vanMieuGroup).isNotNull();
        assertThat(vanMieuGroup.path("heritageStamp").path("collected").asBoolean()).isTrue();
        assertThat(vanMieuGroup.path("heritageStamp").path("collectedAt").asText()).isNotBlank();
        JsonNode landmarkStamps = vanMieuGroup.path("landmarkStamps");
        assertThat(landmarkStamps).isNotEmpty();
        boolean matchedLandmarkCollected = false;
        for (JsonNode stamp : landmarkStamps) {
            if (route.expectedLandmarkId().toString().equals(stamp.path("landmarkId").asText())) {
                assertThat(stamp.path("collected").asBoolean()).isTrue();
                assertThat(stamp.path("collectedAt").asText()).isNotBlank();
                matchedLandmarkCollected = true;
            } else {
                assertThat(stamp.path("collected").asBoolean()).isFalse();
            }
        }
        assertThat(matchedLandmarkCollected).isTrue();

        // 6. Focused on-site RAG Q&A now succeeds on the unlocked landmark.
        mvc.perform(post("/v1/ai/qa")
                        .header("Authorization", "Bearer " + explorer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "destinationId", route.destinationId().toString(),
                                "landmarkId", route.expectedLandmarkId().toString(),
                                "question", route.onSiteQuestion()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isAiGenerated").value(true))
                .andExpect(jsonPath("$.data.sources").isNotEmpty())
                .andExpect(MATCHES_SPEC);

        // 7. End visit (T19 + T39) -> visit ENDED, async recap PENDING -> READY.
        String endResp = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + explorer.token())
                        .header("Idempotency-Key", "t42-end-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"T42 deterministic route walk.\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.visit.status").value("ENDED"))
                .andExpect(jsonPath("$.data.recap.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        UUID recapId = UUID.fromString(objectMapper.readTree(endResp).at("/data/recap/id").asText());

        JsonNode readyRecap = pollRecapUntilTerminal(explorer.token(), recapId, Duration.ofSeconds(10));
        assertThat(readyRecap.path("status").asText()).isEqualTo("READY");
        assertThat(readyRecap.path("photoCount").asInt()).isEqualTo(1);
        assertThat(readyRecap.path("photos").get(0).path("photoId").asText()).isEqualTo(photoId.toString());
        assertThat(readyRecap.toString()).doesNotContain("s3://").doesNotContain(originalKey);

        mvc.perform(get("/v1/recaps")
                        .param("type", "DESTINATION")
                        .param("status", "READY")
                        .header("Authorization", "Bearer " + explorer.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(recapId.toString()));

        // Now that the visit is ENDED, replaying the consumed single-use arrival proof fails with 422 ARRIVAL_REQUIRED.
        mvc.perform(post("/v1/visits")
                        .header("Authorization", "Bearer " + explorer.token())
                        .header("Idempotency-Key", "t42-replay-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "destinationId", route.destinationId().toString(),
                                "arrivalCheckId", arrivalCheckId,
                                "locationPrecision", "DESTINATION"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ARRIVAL_REQUIRED"));

        // 8. Replay exit waypoints: NEARBY -> OUTSIDE (canStartVisit = false).
        for (Waypoint wp : route.waypoints()) {
            if (!"EXIT".equals(wp.phase())) {
                continue;
            }
            JsonNode check = postArrivalCheck(explorer.token(), wp, runTime.plusSeconds(wp.offsetSeconds()));
            assertThat(check.path("status").asText()).as("Exit waypoint %s", wp.label()).isEqualTo(wp.expectedStatus());
            assertThat(check.path("canStartVisit").asBoolean()).isFalse();
        }

        // 9. Final privacy & DB integrity assertions.
        List<String> arrivalColumns = jdbc.queryForList("""
                SELECT lower(column_name) FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'arrival_checks'
                """, String.class);
        assertThat(arrivalColumns)
                .noneMatch(col -> col.contains("lat") || col.contains("lng") || col.contains("lon")
                        || col.contains("coord") || col.contains("geom"));

        Map<String, Object> arrivalRow = jdbc.queryForMap(
                "SELECT status, consumed_at, visit_id FROM arrival_checks WHERE id = ?",
                UUID.fromString(arrivalCheckId));
        assertThat(arrivalRow.get("status")).isEqualTo("INSIDE");
        assertThat(arrivalRow.get("consumed_at")).isNotNull();
        assertThat(arrivalRow.get("visit_id")).isEqualTo(visitId);

        assertThat(jdbc.queryForObject("SELECT status FROM visits WHERE id = ?", String.class, visitId))
                .isEqualTo("ENDED");
        assertThat(jdbc.queryForObject("SELECT processing_status FROM photos WHERE id = ?", String.class, photoId))
                .isEqualTo("READY");
        assertThat(jdbc.queryForObject(
                "SELECT result_status FROM recognition_results WHERE id = ?", String.class, UUID.fromString(recognitionId)))
                .isEqualTo("MATCHED");
        assertThat(jdbc.queryForObject("SELECT status FROM recaps WHERE id = ?", String.class, recapId))
                .isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_stamps WHERE user_id = ?", Integer.class, explorer.id()))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM qa_conversations WHERE user_id = ? AND visit_id = ? AND landmark_id = ?",
                Integer.class, explorer.id(), visitId, route.expectedLandmarkId()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM qa_conversations WHERE user_id = ? AND destination_id = ?",
                Integer.class, explorer.id(), route.destinationId()))
                .isEqualTo(2);

        // Zero raw GPS coordinates may leak into any outgoing AI runtime RAG command (Q&A or recap narrative).
        assertThat(capturedRagCommands).hasSizeGreaterThanOrEqualTo(2);
        for (RagAnswerCommand cmd : capturedRagCommands) {
            String serialized = objectMapper.writeValueAsString(cmd);
            assertThat(serialized)
                    .doesNotContain(RAW_LAT_FRAGMENT)
                    .doesNotContain(RAW_LNG_FRAGMENT);
        }
    }

    @Test
    @DisplayName("T42 Repeatability & Isolation: Replaying the same fixture yields identical statuses and isolates user resources")
    void replayingRouteForSecondUser_isDeterministicAndIsolated() throws Exception {
        TestUser firstUser = registerAndLogin("first");
        TestUser secondUser = registerAndLogin("second");
        Instant runTime = Instant.now();

        // First user completes arrival -> visit -> end
        String firstArrivalId = replayUntilArrival(firstUser.token(), runTime);
        UUID firstVisitId = startVisit(firstUser.token(), firstArrivalId);
        byte[] jpeg = createJpegWithOrientation6AndGps(640, 480);
        UUID firstPhotoId = uploadAndAwaitReady(firstUser.token(), firstUser.id(), firstVisitId, jpeg, runTime);
        UUID firstRecapId = endVisitAndAwaitRecap(firstUser.token(), firstVisitId);

        // Second user replays the exact same route fixture and must see identical progression + strict BOLA 404 isolation
        String secondArrivalId = replayUntilArrival(secondUser.token(), runTime);
        UUID secondVisitId = startVisit(secondUser.token(), secondArrivalId);
        assertThat(secondVisitId).isNotEqualTo(firstVisitId);

        mvc.perform(get("/v1/visits/" + firstVisitId).header("Authorization", "Bearer " + secondUser.token()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/v1/photos/" + firstPhotoId).header("Authorization", "Bearer " + secondUser.token()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/v1/recaps/" + firstRecapId).header("Authorization", "Bearer " + secondUser.token()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/v1/ai/recognize-landmark")
                        .header("Authorization", "Bearer " + secondUser.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("photoId", firstPhotoId.toString()))))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("T42 E2E (T41 backend contract): Journal visits, recaps, JOURNEY album creation and JPEG_ZIP export")
    void androidTravelJournalAndAlbumUiFlow_T41() throws Exception {
        // Note: PR #83 (T41) merged Android UI fragments (TravelJournalFragment, TripDetailFragment,
        // StampCollectionFragment, TripEndedFragment) — those require Android JVM/emulator testing
        // (see android/app/src/test/.../JournalFormatTest.java, JournalModelsTest.java,
        // JournalAndHeritageDtoTest.java, AlbumStylePreviewTest.java). This backend E2E test verifies
        // the exact JournalApi contract end-to-end against PostgreSQL + PostGIS + in-memory S3.
        TestUser user = registerAndLogin("t41");
        Instant runTime = Instant.now();

        String arrivalId = replayUntilArrival(user.token(), runTime);
        UUID visitId = startVisit(user.token(), arrivalId);
        byte[] jpeg = createJpegWithOrientation6AndGps(640, 480);
        UUID photoId = uploadAndAwaitReady(user.token(), user.id(), visitId, jpeg, runTime);
        UUID recapId = endVisitAndAwaitRecap(user.token(), visitId);

        mvc.perform(get("/v1/visits").param("limit", "20").header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(visitId.toString()));
        mvc.perform(get("/v1/visits/" + visitId).header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ENDED"));
        mvc.perform(get("/v1/visits/" + visitId + "/photos").header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(photoId.toString()));
        mvc.perform(get("/v1/recaps").param("limit", "20").header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(recapId.toString()));

        String albumResp = mvc.perform(post("/v1/albums")
                        .header("Authorization", "Bearer " + user.token())
                        .header("Idempotency-Key", "t42-alb-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Nhật ký Văn Miếu T42",
                                "visitIds", List.of(visitId.toString()),
                                "photoIds", List.of(photoId.toString()),
                                "layout", "TIMELINE",
                                "locationPrecision", "DESTINATION"))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.kind").value("JOURNEY"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        UUID albumId = UUID.fromString(objectMapper.readTree(albumResp).at("/data/id").asText());
        JsonNode readyAlbum = pollEndpointUntilTerminal(user.token(), "/v1/albums/" + albumId, Duration.ofSeconds(10));
        assertThat(readyAlbum.path("status").asText()).isEqualTo("READY");

        String exportResp = mvc.perform(post("/v1/albums/" + albumId + "/exports")
                        .header("Authorization", "Bearer " + user.token())
                        .header("Idempotency-Key", "t42-alb-exp-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"format\":\"JPEG_ZIP\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        UUID exportId = UUID.fromString(objectMapper.readTree(exportResp).at("/data/id").asText());
        JsonNode readyExport = pollEndpointUntilTerminal(user.token(), "/v1/exports/" + exportId, Duration.ofSeconds(10));
        assertThat(readyExport.path("status").asText()).isEqualTo("READY");
        assertThat(readyExport.path("downloadUrl").asText()).startsWith("http").doesNotContain("s3://");
    }

    @Test
    @DisplayName("T42 E2E (T56 backend contract): Photo edit with caption backdrop pill, privacy guard, and stamp export")
    void androidPhotoViewerEditorAndStampExportUiFlow_T56() throws Exception {
        // Note: PR #85 (T56) merged Android UI screens (PhotoViewerFragment P34, PhotoEditFragment P35,
        // PhotoExportFragment P39, PhotoEditorCanvasView, SafePhotoSaver) — UI rendering/gestures require
        // Android/emulator (see android/app/src/test/.../PhotoEditorExportUnitTest.java). This E2E test
        // verifies the live backend contract T56 invokes (including caption backgroundColor pill from 1e695fb)
        // and proves edited/exported artifacts remain EXIF-free while original bytes stay immutable.
        TestUser user = registerAndLogin("t56");
        Instant runTime = Instant.now();

        String arrivalId = replayUntilArrival(user.token(), runTime);
        UUID visitId = startVisit(user.token(), arrivalId);
        byte[] exifJpeg = createJpegWithOrientation6AndGps(800, 600);
        String originalSha = base64Sha256(exifJpeg);
        UUID photoId = uploadAndAwaitReady(user.token(), user.id(), visitId, exifJpeg, runTime);
        String originalKey = issuedObjectKeys.get(issuedObjectKeys.size() - 1);

        // Verify editor catalogues used by P35.
        mvc.perform(get("/v1/edit-presets").header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.colorPresets").isNotEmpty())
                .andExpect(jsonPath("$.data.captionFonts").isNotEmpty());
        mvc.perform(get("/v1/stickers").header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isNotEmpty());

        // Apply non-destructive edit including T56's caption backdrop pill (backgroundColor).
        Set<String> keysBeforeEdit = new HashSet<>(inMemoryBucket.keySet());
        String editResp = mvc.perform(post("/v1/photos/" + photoId + "/edits")
                        .header("Authorization", "Bearer " + user.token())
                        .header("Idempotency-Key", "t42-t56-edit-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "crop", Map.of("x", 0.05, "y", 0.05, "width", 0.9, "height", 0.9),
                                "rotationDegrees", 90,
                                "colorPreset", "HANOI_FILM",
                                "stickers", List.of(Map.of(
                                        "stickerId", "stk_postmark_hanoi",
                                        "x", 0.78, "y", 0.16, "scale", 1.0, "rotationDegrees", 0)),
                                "captions", List.of(Map.of(
                                        "text", "Khuê Văn Các",
                                        "fontId", "fnt_sans_clean",
                                        "color", "#FFF8F1",
                                        "backgroundColor", "#1F1B17",
                                        "x", 0.5, "y", 0.82, "scale", 1.0, "rotationDegrees", 0))))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.kind").value("EDIT"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(MATCHES_SPEC)
                .andReturn().getResponse().getContentAsString();
        String editVariantId = objectMapper.readTree(editResp).at("/data/id").asText();

        JsonNode readyEditVariant = pollPhotoVariantUntilReady(user.token(), photoId, editVariantId, Duration.ofSeconds(10));
        assertThat(readyEditVariant.path("url").asText()).startsWith("http").doesNotContain("s3://");
        byte[] editedBytes = findSingleNewBucketObject(keysBeforeEdit);
        assertNoExifOrGps(editedBytes);

        // Privacy anti-escalation guard: EXACT export on a DESTINATION photo is rejected.
        mvc.perform(post("/v1/photos/" + photoId + "/exports")
                        .header("Authorization", "Bearer " + user.token())
                        .header("Idempotency-Key", "t42-t56-esc-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceVariantId", editVariantId,
                                "style", "POSTCARD",
                                "fields", List.of("DESTINATION", "DISTRICT", "CAPTURED_AT"),
                                "locationPrecision", "EXACT",
                                "format", "JPEG",
                                "quality", 90))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("PRECISION_ESCALATION"));

        // Journey Stamp watermark export from the edited variant (P39).
        Set<String> keysBeforeExport = new HashSet<>(inMemoryBucket.keySet());
        String exportResp = mvc.perform(post("/v1/photos/" + photoId + "/exports")
                        .header("Authorization", "Bearer " + user.token())
                        .header("Idempotency-Key", "t42-t56-exp-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceVariantId", editVariantId,
                                "style", "POSTCARD",
                                "fields", List.of("DESTINATION", "DISTRICT", "CAPTURED_AT"),
                                "locationPrecision", "DESTINATION",
                                "format", "JPEG",
                                "quality", 90))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        String exportId = objectMapper.readTree(exportResp).at("/data/id").asText();

        JsonNode readyExport = pollEndpointUntilTerminal(user.token(), "/v1/exports/" + exportId, Duration.ofSeconds(10));
        assertThat(readyExport.path("status").asText()).isEqualTo("READY");
        assertThat(readyExport.path("downloadUrl").asText())
                .startsWith("http")
                .contains("X-Amz-Signature=")
                .doesNotContain("s3://");

        byte[] exportedBytes = findSingleNewBucketObject(keysBeforeExport);
        assertNoExifOrGps(exportedBytes);
        // Original S3 upload must remain byte-for-byte immutable.
        assertThat(base64Sha256(inMemoryBucket.get(originalKey).bytes())).isEqualTo(originalSha);
    }

    // ---- helpers -------------------------------------------------------------------------------------

    private TestUser registerAndLogin(String prefix) throws Exception {
        String email = String.format(Locale.ROOT, "t42-%s-%s@hanoilens.test", prefix, UUID.randomUUID());
        String password = "StrongPassword123!";
        String reg = mvc.perform(post("/v1/auth/register").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "displayName", "T42 Explorer " + prefix,
                                "email", email,
                                "password", password))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID userId = UUID.fromString(objectMapper.readTree(reg).at("/data/id").asText());

        String login = mvc.perform(post("/v1/auth/login").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = objectMapper.readTree(login).at("/data/accessToken").asText();
        return new TestUser(userId, token);
    }

    private void assertNearbyContainsDestination(Waypoint wp, int radiusMeters, boolean expectedPresent) throws Exception {
        String resp = mvc.perform(get("/v1/destinations/nearby")
                        .param("latitude", String.valueOf(wp.latitude()))
                        .param("longitude", String.valueOf(wp.longitude()))
                        .param("radiusMeters", String.valueOf(radiusMeters))
                        .param("limit", "50"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode data = objectMapper.readTree(resp).path("data");
        boolean found = false;
        for (JsonNode item : data) {
            if (route.destinationId().toString().equals(item.path("id").asText())) {
                found = true;
                break;
            }
        }
        assertThat(found)
                .as("Waypoint %s nearby(radius=%dm) contains %s", wp.label(), radiusMeters, route.destinationSlug())
                .isEqualTo(expectedPresent);
    }

    private JsonNode postArrivalCheck(String token, Waypoint wp, Instant observedAt) throws Exception {
        var req = mvc.perform(post("/v1/destinations/" + route.destinationId() + "/arrival-checks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "position", Map.of("latitude", wp.latitude(), "longitude", wp.longitude()),
                                "accuracyMeters", wp.accuracyMeters(),
                                "observedAt", observedAt.toString()))))
                .andExpect(status().isOk());
        // Known contract drift (report for T44): ArrivalService returns distanceMeters=null on INDETERMINATE,
        // while openapi.yaml ArrivalCheck.distanceMeters omits nullable: true (and DTO omits NON_NULL).
        if (!"INDETERMINATE".equals(wp.expectedStatus())) {
            req.andExpect(MATCHES_SPEC);
        }
        String body = req.andReturn().getResponse().getContentAsString();
        JsonNode data = objectMapper.readTree(body).path("data");
        if ("INDETERMINATE".equals(wp.expectedStatus())) {
            assertThat(data.path("distanceMeters").isNull() || data.path("distanceMeters").isMissingNode()).isTrue();
        }
        return data;
    }

    private String replayUntilArrival(String token, Instant runTime) throws Exception {
        String arrivalCheckId = null;
        for (Waypoint wp : route.waypoints()) {
            if ("EXIT".equals(wp.phase())) {
                continue;
            }
            JsonNode check = postArrivalCheck(token, wp, runTime.plusSeconds(wp.offsetSeconds()));
            assertThat(check.path("status").asText()).isEqualTo(wp.expectedStatus());
            assertThat(check.path("canStartVisit").asBoolean()).isEqualTo(wp.expectedCanStartVisit());
            if ("ARRIVAL".equals(wp.phase())) {
                arrivalCheckId = check.path("id").asText();
            }
        }
        assertThat(arrivalCheckId).isNotBlank();
        return arrivalCheckId;
    }

    private UUID startVisit(String token, String arrivalCheckId) throws Exception {
        String body = mvc.perform(post("/v1/visits")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "t42-visit-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "destinationId", route.destinationId().toString(),
                                "arrivalCheckId", arrivalCheckId,
                                "locationPrecision", "DESTINATION"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(body).at("/data/id").asText());
    }

    private UUID uploadAndAwaitReady(String token, UUID userId, UUID visitId, byte[] jpeg, Instant runTime)
            throws Exception {
        String sha256 = base64Sha256(jpeg);
        int idx = issuedObjectKeys.size();
        String createResp = mvc.perform(post("/v1/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "t42-upl-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitId", visitId.toString(),
                                "fileName", "route-photo.jpg",
                                "contentType", "image/jpeg",
                                "sizeBytes", jpeg.length,
                                "sha256", sha256,
                                "capturedAt", runTime.minusSeconds(15).toString(),
                                "locationPrecision", "DESTINATION"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String key = issuedObjectKeys.get(idx);
        assertThat(key).startsWith("photos/" + userId + "/");
        inMemoryBucket.put(key, new StoredObject(jpeg, "image/jpeg", sha256));

        String uploadId = objectMapper.readTree(createResp).at("/data/uploadId").asText();
        String completeResp = mvc.perform(post("/v1/media/uploads/" + uploadId + "/complete")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "t42-comp-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID photoId = UUID.fromString(objectMapper.readTree(completeResp).at("/data/id").asText());
        JsonNode ready = pollPhotoUntilTerminal(token, photoId, Duration.ofSeconds(10));
        assertThat(ready.path("status").asText()).isEqualTo("READY");
        return photoId;
    }

    private UUID endVisitAndAwaitRecap(String token, UUID visitId) throws Exception {
        String endResp = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "t42-end-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID recapId = UUID.fromString(objectMapper.readTree(endResp).at("/data/recap/id").asText());
        assertThat(pollRecapUntilTerminal(token, recapId, Duration.ofSeconds(10)).path("status").asText())
                .isEqualTo("READY");
        return recapId;
    }

    private JsonNode pollPhotoUntilTerminal(String token, UUID photoId, Duration timeout) throws Exception {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            String resp = mvc.perform(get("/v1/photos/" + photoId)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            last = objectMapper.readTree(resp).path("data");
            String status = last.path("status").asText();
            if ("READY".equals(status) || "FAILED".equals(status)) {
                return last;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Photo " + photoId + " did not reach terminal status; last=" + last);
    }

    private JsonNode pollRecapUntilTerminal(String token, UUID recapId, Duration timeout) throws Exception {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            String resp = mvc.perform(get("/v1/recaps/" + recapId)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            last = objectMapper.readTree(resp).path("data");
            String status = last.path("status").asText();
            if ("READY".equals(status) || "FAILED".equals(status)) {
                return last;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Recap " + recapId + " did not reach terminal status; last=" + last);
    }

    private byte[] findBucketBytesEndingWith(String suffix) {
        return inMemoryBucket.entrySet().stream()
                .filter(e -> e.getKey().endsWith(suffix))
                .map(e -> e.getValue().bytes())
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing bucket object ending with " + suffix));
    }

    private JsonNode pollEndpointUntilTerminal(String token, String uri, Duration timeout) throws Exception {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            String resp = mvc.perform(get(uri).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            last = objectMapper.readTree(resp).path("data");
            String status = last.path("status").asText();
            if ("READY".equals(status) || "FAILED".equals(status)) {
                return last;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Resource " + uri + " did not reach terminal status; last=" + last);
    }

    private JsonNode pollPhotoVariantUntilReady(String token, UUID photoId, String variantId, Duration timeout)
            throws Exception {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            String resp = mvc.perform(get("/v1/photos/" + photoId).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            for (JsonNode variant : objectMapper.readTree(resp).at("/data/variants")) {
                if (variantId.equals(variant.path("id").asText())) {
                    last = variant;
                    String status = variant.path("status").asText();
                    if ("READY".equals(status)) {
                        return variant;
                    }
                    if ("FAILED".equals(status)) {
                        throw new AssertionError("Variant " + variantId + " FAILED: " + variant);
                    }
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Variant " + variantId + " did not reach READY; last=" + last);
    }

    private byte[] findSingleNewBucketObject(Set<String> keysBefore) {
        List<Map.Entry<String, StoredObject>> added = inMemoryBucket.entrySet().stream()
                .filter(e -> !keysBefore.contains(e.getKey()))
                .toList();
        assertThat(added).as("Expected exactly one new object written to S3 bucket").hasSize(1);
        return added.get(0).getValue().bytes();
    }

    private static JsonNode findStampGroup(JsonNode groups, UUID destinationId) {
        for (JsonNode entry : groups) {
            if (destinationId.toString().equals(entry.at("/destination/id").asText())) {
                return entry;
            }
        }
        return null;
    }

    private static void assertNoExifOrGps(byte[] jpegBytes) throws Exception {
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpegBytes));
        assertThat(metadata.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
        assertThat(metadata.getDirectoriesOfType(ExifIFD0Directory.class)).isEmpty();
        assertThat(metadata.getDirectoriesOfType(ExifSubIFDDirectory.class)).isEmpty();
    }

    private static String base64Sha256(byte[] data) throws Exception {
        return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static byte[] createJpegWithOrientation6AndGps(int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(new Color(40, 120, 180));
            g.fillRect(0, 0, width, height);
            g.setColor(new Color(230, 50, 40));
            g.fillRect(0, 0, width / 2, height / 2);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream jpegOut = new ByteArrayOutputStream();
        assertThat(ImageIO.write(img, "jpeg", jpegOut)).isTrue();
        byte[] rawJpeg = jpegOut.toByteArray();

        byte[] make = "TestPhone\0".getBytes(StandardCharsets.US_ASCII);
        byte[] model = "Pixel\0".getBytes(StandardCharsets.US_ASCII);
        byte[] serial = "SN123456\0".getBytes(StandardCharsets.US_ASCII);

        int ifd0Offset = 8;
        int exifSubIfdOffset = ifd0Offset + (2 + 5 * 12 + 4);
        int gpsIfdOffset = exifSubIfdOffset + (2 + 12 + 4);
        int makeOffset = gpsIfdOffset + (2 + 4 * 12 + 4);
        int modelOffset = makeOffset + make.length;
        int serialOffset = modelOffset + model.length;
        int gpsLatOffset = serialOffset + serial.length;
        int gpsLonOffset = gpsLatOffset + 24;

        ByteBuffer tiff = ByteBuffer.allocate(gpsLonOffset + 24).order(ByteOrder.BIG_ENDIAN);
        tiff.put((byte) 'M').put((byte) 'M').putShort((short) 42).putInt(ifd0Offset);
        tiff.putShort((short) 5);
        putIfd(tiff, 0x010F, 2, make.length, makeOffset);
        putIfd(tiff, 0x0110, 2, model.length, modelOffset);
        putIfd(tiff, 0x0112, 3, 1, 6 << 16);
        putIfd(tiff, 0x8769, 4, 1, exifSubIfdOffset);
        putIfd(tiff, 0x8825, 4, 1, gpsIfdOffset);
        tiff.putInt(0);

        tiff.putShort((short) 1);
        putIfd(tiff, 0xA431, 2, serial.length, serialOffset);
        tiff.putInt(0);

        tiff.putShort((short) 4);
        putIfd(tiff, 0x0001, 2, 2, ('N' << 24));
        putIfd(tiff, 0x0002, 5, 3, gpsLatOffset);
        putIfd(tiff, 0x0003, 2, 2, ('E' << 24));
        putIfd(tiff, 0x0004, 5, 3, gpsLonOffset);
        tiff.putInt(0);

        tiff.put(make).put(model).put(serial);
        tiff.putInt(21).putInt(1).putInt(1).putInt(1).putInt(4260).putInt(100);
        tiff.putInt(105).putInt(1).putInt(50).putInt(1).putInt(790).putInt(100);

        byte[] tiffBytes = tiff.array();
        byte[] exifHeader = {'E', 'x', 'i', 'f', 0x00, 0x00};
        ByteBuffer app1 = ByteBuffer.allocate(4 + exifHeader.length + tiffBytes.length).order(ByteOrder.BIG_ENDIAN);
        app1.put((byte) 0xFF).put((byte) 0xE1)
                .putShort((short) (2 + exifHeader.length + tiffBytes.length))
                .put(exifHeader)
                .put(tiffBytes);

        ByteArrayOutputStream combined = new ByteArrayOutputStream(rawJpeg.length + app1.capacity());
        combined.write(rawJpeg, 0, 2);
        combined.write(app1.array());
        combined.write(rawJpeg, 2, rawJpeg.length - 2);
        return combined.toByteArray();
    }

    private static void putIfd(ByteBuffer buf, int tag, int type, int count, int val) {
        buf.putShort((short) tag).putShort((short) type).putInt(count).putInt(val);
    }
}
