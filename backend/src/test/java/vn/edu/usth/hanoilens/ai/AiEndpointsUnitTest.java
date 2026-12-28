package vn.edu.usth.hanoilens.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers;
import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.GpsDirectory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.sun.net.httpserver.HttpServer;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.DestinationRef;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.LandmarkRef;
import vn.edu.usth.hanoilens.modules.destination.VisitProgressLookup;
import vn.edu.usth.hanoilens.modules.destination.adapter.HttpRagInferenceClient;
import vn.edu.usth.hanoilens.modules.destination.repository.KnowledgeRagRepository;
import vn.edu.usth.hanoilens.modules.destination.repository.KnowledgeRagRepository.RetrievedChunk;
import vn.edu.usth.hanoilens.modules.destination.service.HistoricalQaService;
import vn.edu.usth.hanoilens.modules.media.adapter.HttpVisionInferenceClient;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;
import vn.edu.usth.hanoilens.modules.media.service.LandmarkRecognitionService;
import vn.edu.usth.hanoilens.shared.AiExceptionHandler;
import vn.edu.usth.hanoilens.shared.AiProperties;
import vn.edu.usth.hanoilens.shared.AiRateLimiter;
import vn.edu.usth.hanoilens.shared.GlobalExceptionHandler;
import vn.edu.usth.hanoilens.shared.RequestIdFilter;

/**
 * Unit, privacy, rate-limit, and OpenAPI 3.0 contract tests for T36 AI endpoints
 * ({@code POST /v1/ai/recognize-landmark} and {@code POST /v1/ai/qa}).
 */
class AiEndpointsUnitTest {

    private final ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private HttpServer aiServer;
    private String aiBaseUrl;
    private ResultMatcher matchesSpec;

    @BeforeEach
    void setUp() throws Exception {
        aiServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        aiServer.start();
        aiBaseUrl = "http://127.0.0.1:" + aiServer.getAddress().getPort();

        String specUri = Paths.get("openapi.yaml").toAbsolutePath().toUri().toString();
        OpenApiInteractionValidator validator = OpenApiInteractionValidator.createForSpecificationUrl(specUri)
                .withBasePathOverride("/v1")
                .build();
        matchesSpec = OpenApiValidationMatchers.openApi().isValid(validator);
    }

    @AfterEach
    void tearDown() {
        if (aiServer != null) {
            aiServer.stop(0);
        }
    }

    private static HandlerMethodArgumentResolver jwtResolver(UUID userId) {
        Jwt jwt = Jwt.withTokenValue("test-jwt")
                .header("alg", "HS256")
                .subject(userId.toString())
                .claim("role", "USER")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(900))
                .build();
        return new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return Jwt.class.isAssignableFrom(parameter.getParameterType());
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                    NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                return jwt;
            }
        };
    }

    /** Builds a JPEG byte array with a simulated EXIF APP1 segment containing GPS coordinates. */
    private static byte[] createJpegWithSimulatedGpsExifSegment() throws Exception {
        BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(166, 58, 42));
        g.fillRect(0, 0, 32, 32);
        g.dispose();

        ByteArrayOutputStream rawOut = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", rawOut);
        byte[] cleanJpeg = rawOut.toByteArray();

        // Inject an APP1 (0xFFE1) segment right after SOI (0xFFD8) carrying GPS coordinate text
        byte[] fakeExifPayload = "Exif\0\0GPSLatitude=21.028511;GPSLongitude=105.835536".getBytes(StandardCharsets.US_ASCII);
        int segLen = fakeExifPayload.length + 2;
        ByteArrayOutputStream withApp1 = new ByteArrayOutputStream();
        withApp1.write(0xFF);
        withApp1.write(0xD8);
        withApp1.write(0xFF);
        withApp1.write(0xE1);
        withApp1.write((segLen >> 8) & 0xFF);
        withApp1.write(segLen & 0xFF);
        withApp1.write(fakeExifPayload);
        withApp1.write(cleanJpeg, 2, cleanJpeg.length - 2);
        return withApp1.toByteArray();
    }

    private Object instantiatePackageController(String fqcn, Class<?>[] paramTypes, Object[] args) throws Exception {
        var ctor = Class.forName(fqcn).getDeclaredConstructor(paramTypes);
        ctor.setAccessible(true);
        return ctor.newInstance(args);
    }

    @Test
    void recognizeLandmarkStripsCoordinatesEnforcesThresholdAndMatchesSpec() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID destinationId = UUID.randomUUID();
        UUID landmarkId = UUID.randomUUID();
        UUID photoId = UUID.randomUUID();

        List<String> capturedPayloads = new CopyOnWriteArrayList<>();
        aiServer.createContext("/internal/vision/classify", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            capturedPayloads.add(body);
            byte[] resp = ("{\"landmark_id\":\"" + landmarkId + "\",\"confidence\":0.94}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });

        PhotoRepository photoRepo = mock(PhotoRepository.class);
        S3StorageAdapter storage = mock(S3StorageAdapter.class);
        DestinationApi destinationApi = mock(DestinationApi.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        Photo photo = new Photo(photoId, userId, UUID.randomUUID(), destinationId, null,
                "s3://hanoilens-media/originals/test.jpg", Instant.now(), "EXACT", Photo.STATUS_READY);
        when(photoRepo.findByIdAndUserId(photoId, userId)).thenReturn(Optional.of(photo));
        when(storage.extractObjectKey("s3://hanoilens-media/originals/test.jpg")).thenReturn(Optional.of("originals/test.jpg"));
        when(storage.getObjectBytes(eq("originals/test.jpg"), anyLong())).thenReturn(Optional.of(createJpegWithSimulatedGpsExifSegment()));
        when(destinationApi.findLandmark(landmarkId)).thenReturn(Optional.of(
                new LandmarkRef(landmarkId, destinationId, "Khuê Văn Các", true)));

        AiProperties aiProps = new AiProperties(aiBaseUrl, Duration.ofSeconds(3), Duration.ofSeconds(5),
                0.75, 4, 2, Duration.ofMinutes(1), 15);
        MediaProperties mediaProps = new MediaProperties();
        HttpVisionInferenceClient visionClient = new HttpVisionInferenceClient(aiProps, mapper);
        LandmarkRecognitionService service = new LandmarkRecognitionService(
                photoRepo, storage, destinationApi, visionClient, aiProps, mediaProps, jdbc);
        AiRateLimiter limiter = new AiRateLimiter(aiProps);

        Object controller = instantiatePackageController(
                "vn.edu.usth.hanoilens.modules.media.controller.LandmarkRecognitionController",
                new Class<?>[]{LandmarkRecognitionService.class, AiRateLimiter.class},
                new Object[]{service, limiter});

        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AiExceptionHandler(), new GlobalExceptionHandler())
                .setCustomArgumentResolvers(jwtResolver(userId))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .addFilters(new RequestIdFilter())
                .build();

        // 1. Confident match -> 200 RECOGNIZED, matches OpenAPI spec
        mvc.perform(post("/v1/ai/recognize-landmark")
                        .header("Authorization", "Bearer test-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoId\":\"" + photoId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(AiRateLimiter.HEADER_LIMIT, "2"))
                .andExpect(header().string(AiRateLimiter.HEADER_REMAINING, "1"))
                .andExpect(jsonPath("$.data.result").value("RECOGNIZED"))
                .andExpect(jsonPath("$.data.landmarkId").value(landmarkId.toString()))
                .andExpect(jsonPath("$.data.confidence").value(0.94))
                .andExpect(matchesSpec);

        // Verify privacy guarantee: ZERO coordinates or GPS EXIF sent to AI runtime!
        assertThat(capturedPayloads).hasSize(1);
        String sentRawJson = capturedPayloads.get(0);
        assertThat(sentRawJson)
                .doesNotContain("latitude")
                .doesNotContain("longitude")
                .doesNotContain("21.028511")
                .doesNotContain("105.835536")
                .doesNotContain(userId.toString());

        JsonNode sentJson = mapper.readTree(sentRawJson);
        assertThat(sentJson.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("image_base64", "content_type", "destination_id");

        byte[] sentImageBytes = Base64.getDecoder().decode(sentJson.get("image_base64").asText());
        String sentAscii = new String(sentImageBytes, StandardCharsets.ISO_8859_1);
        assertThat(sentAscii).doesNotContain("21.028511").doesNotContain("105.835536").doesNotContain("GPSLatitude");
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(sentImageBytes));
        assertThat(metadata.getDirectoriesOfType(GpsDirectory.class)).isEmpty();

        // 2. Foreign / missing photo -> 404 NOT_FOUND (uses 2nd token in 2-req quota)
        mvc.perform(post("/v1/ai/recognize-landmark")
                        .header("Authorization", "Bearer test-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isNotFound())
                .andExpect(matchesSpec);

        // 3. 3rd call exceeds AI rate limit (2/min) -> 429 RATE_LIMITED with Retry-After, matches OpenAPI spec
        mvc.perform(post("/v1/ai/recognize-landmark")
                        .header("Authorization", "Bearer test-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoId\":\"" + photoId + "\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"))
                .andExpect(matchesSpec);
    }

    @Test
    void lowConfidenceVisionPredictionReturnsUnknownWithNullLandmarkId() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID destinationId = UUID.randomUUID();
        UUID landmarkId = UUID.randomUUID();
        UUID photoId = UUID.randomUUID();

        aiServer.createContext("/internal/vision/classify", exchange -> {
            byte[] resp = ("{\"landmark_id\":\"" + landmarkId + "\",\"confidence\":0.52}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });

        PhotoRepository photoRepo = mock(PhotoRepository.class);
        S3StorageAdapter storage = mock(S3StorageAdapter.class);
        DestinationApi destinationApi = mock(DestinationApi.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        Photo photo = new Photo(photoId, userId, UUID.randomUUID(), destinationId, null,
                "s3://hanoilens-media/originals/low.jpg", Instant.now(), "DESTINATION", Photo.STATUS_READY);
        when(photoRepo.findByIdAndUserId(photoId, userId)).thenReturn(Optional.of(photo));
        when(storage.extractObjectKey("s3://hanoilens-media/originals/low.jpg")).thenReturn(Optional.of("originals/low.jpg"));
        when(storage.getObjectBytes(eq("originals/low.jpg"), anyLong())).thenReturn(Optional.of(createJpegWithSimulatedGpsExifSegment()));

        AiProperties aiProps = new AiProperties(aiBaseUrl, Duration.ofSeconds(3), Duration.ofSeconds(5),
                0.75, 4, 10, Duration.ofMinutes(1), 15);
        LandmarkRecognitionService service = new LandmarkRecognitionService(
                photoRepo, storage, destinationApi, new HttpVisionInferenceClient(aiProps, mapper),
                aiProps, new MediaProperties(), jdbc);

        Object controller = instantiatePackageController(
                "vn.edu.usth.hanoilens.modules.media.controller.LandmarkRecognitionController",
                new Class<?>[]{LandmarkRecognitionService.class, AiRateLimiter.class},
                new Object[]{service, new AiRateLimiter(aiProps)});

        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AiExceptionHandler(), new GlobalExceptionHandler())
                .setCustomArgumentResolvers(jwtResolver(userId))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .addFilters(new RequestIdFilter())
                .build();

        mvc.perform(post("/v1/ai/recognize-landmark")
                        .header("Authorization", "Bearer test-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoId\":\"" + photoId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result").value("UNKNOWN"))
                .andExpect(jsonPath("$.data.landmarkId").isEmpty())
                .andExpect(jsonPath("$.data.confidence").value(0.52))
                .andExpect(matchesSpec);
    }

    @Test
    void historicalQaHandlesPreviewAndOnSiteScopesRejectsLockedLandmarksAnd503Fallback() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID destinationId = UUID.randomUUID();
        UUID unlockedLandmarkId = UUID.randomUUID();
        UUID lockedLandmarkId = UUID.randomUUID();
        UUID chunkId = UUID.randomUUID();

        List<String> capturedRagPayloads = new CopyOnWriteArrayList<>();
        aiServer.createContext("/internal/rag/embed", exchange -> {
            capturedRagPayloads.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            List<Double> vec = Collections.nCopies(768, 0.01);
            byte[] resp = mapper.writeValueAsBytes(java.util.Map.of("dimension", 768, "embedding", vec));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        aiServer.createContext("/internal/rag/answer", exchange -> {
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            capturedRagPayloads.add(reqBody);
            if (reqBody.contains("TRIGGER_503")) {
                exchange.sendResponseHeaders(500, -1);
                exchange.close();
                return;
            }
            // Include one verified chunk citation and one hallucinated chunk ID to verify backend filtering
            String fakeChunkId = UUID.randomUUID().toString();
            String respJson = """
                    {
                      "answer": "Khuê Văn Các được xây dựng năm 1805 và là biểu tượng của Thủ đô Hà Nội.",
                      "grounded": true,
                      "cited_chunk_ids": ["%s", "%s"],
                      "sources": [
                        {"chunk_id": "%s", "source_title": "Trung tâm Văn Miếu", "source_url": "https://vanmieu.gov.vn/khue-van-cac/"},
                        {"chunk_id": "%s", "source_title": "Hallucinated Source", "source_url": "https://evil.example/fake"}
                      ]
                    }
                    """.formatted(chunkId, fakeChunkId, chunkId, fakeChunkId);
            byte[] resp = respJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });

        DestinationApi destinationApi = mock(DestinationApi.class);
        VisitProgressLookup visitProgress = mock(VisitProgressLookup.class);
        KnowledgeRagRepository ragRepo = mock(KnowledgeRagRepository.class);

        when(destinationApi.findPublishedDestination(destinationId)).thenReturn(Optional.of(
                new DestinationRef(destinationId, "van-mieu-quoc-tu-giam", "Văn Miếu - Quốc Tử Giám", "Đống Đa")));
        when(destinationApi.findLandmark(unlockedLandmarkId)).thenReturn(Optional.of(
                new LandmarkRef(unlockedLandmarkId, destinationId, "Khuê Văn Các", true)));
        when(destinationApi.findLandmark(lockedLandmarkId)).thenReturn(Optional.of(
                new LandmarkRef(lockedLandmarkId, destinationId, "Nhà Thái Học", false)));

        when(visitProgress.findUnlockedLandmarkIds(userId, destinationId)).thenReturn(Set.of(unlockedLandmarkId));
        when(visitProgress.findLatestVisitId(userId, destinationId)).thenReturn(Optional.empty());
        when(ragRepo.findTopChunks(eq(destinationId), any(), any(), anyList(), anyInt())).thenReturn(List.of(
                new RetrievedChunk(chunkId, destinationId, unlockedLandmarkId,
                        "Khuê Văn Các xây năm 1805.", "Trung tâm Văn Miếu",
                        "https://vanmieu.gov.vn/khue-van-cac/", 0.91)));

        AiProperties aiProps = new AiProperties(aiBaseUrl, Duration.ofSeconds(3), Duration.ofSeconds(5),
                0.75, 4, 20, Duration.ofMinutes(1), 15);
        HistoricalQaService qaService = new HistoricalQaService(
                destinationApi, visitProgress, ragRepo, new HttpRagInferenceClient(aiProps, mapper), aiProps);

        Object controller = instantiatePackageController(
                "vn.edu.usth.hanoilens.modules.destination.controller.HistoricalQaController",
                new Class<?>[]{HistoricalQaService.class, AiRateLimiter.class},
                new Object[]{qaService, new AiRateLimiter(aiProps)});

        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AiExceptionHandler(), new GlobalExceptionHandler())
                .setCustomArgumentResolvers(jwtResolver(userId))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .addFilters(new RequestIdFilter())
                .build();

        // 1. Locked landmark focus -> 422 LANDMARK_LOCKED, matches OpenAPI spec
        mvc.perform(post("/v1/ai/qa")
                        .header("Authorization", "Bearer test-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "destinationId": "%s",
                                  "landmarkId": "%s",
                                  "question": "Nhà Thái Học thờ ai?",
                                  "locale": "vi-VN"
                                }
                                """.formatted(destinationId, lockedLandmarkId)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("LANDMARK_LOCKED"))
                .andExpect(matchesSpec);

        // 2. Unlocked landmark focus -> 200 OK, filters hallucinated source, normalizes locale, matches spec
        mvc.perform(post("/v1/ai/qa")
                        .header("Authorization", "Bearer test-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "destinationId": "%s",
                                  "landmarkId": "%s",
                                  "question": "Khuê Văn Các được xây năm nào?",
                                  "locale": "vi-VN"
                                }
                                """.formatted(destinationId, unlockedLandmarkId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isAiGenerated").value(true))
                .andExpect(jsonPath("$.data.sources.length()").value(1))
                .andExpect(jsonPath("$.data.sources[0].title").value("Trung tâm Văn Miếu"))
                .andExpect(matchesSpec);

        // Verify payloads sent to AI runtime contain normalized locale "vi" and NO coordinates / userId
        assertThat(capturedRagPayloads).hasSize(2);
        for (String payload : capturedRagPayloads) {
            assertThat(payload)
                    .doesNotContain("latitude")
                    .doesNotContain("longitude")
                    .doesNotContain(userId.toString());
        }
        assertThat(mapper.readTree(capturedRagPayloads.get(1)).path("locale").asText()).isEqualTo("vi");

        // 3. AI runtime failure -> 503 AI_UNAVAILABLE with Retry-After header, matches OpenAPI spec
        mvc.perform(post("/v1/ai/qa")
                        .header("Authorization", "Bearer test-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "destinationId": "%s",
                                  "question": "TRIGGER_503"
                                }
                                """.formatted(destinationId)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "15"))
                .andExpect(jsonPath("$.error.code").value("AI_UNAVAILABLE"))
                .andExpect(matchesSpec);
    }

    @Test
    void recognizeLandmarkRejectsProcessingPhotoAndUnlockHeritageWorksWithGps() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID destinationId = UUID.randomUUID();
        UUID landmarkId = UUID.randomUUID();
        UUID visitId = UUID.randomUUID();
        UUID processingPhotoId = UUID.randomUUID();

        List<String> capturedPayloads = new CopyOnWriteArrayList<>();
        aiServer.createContext("/internal/vision/classify", exchange -> {
            capturedPayloads.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = ("{\"landmark_id\":\"" + landmarkId + "\",\"confidence\":0.92}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });

        PhotoRepository photoRepo = mock(PhotoRepository.class);
        S3StorageAdapter storage = mock(S3StorageAdapter.class);
        DestinationApi destinationApi = mock(DestinationApi.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        vn.edu.usth.hanoilens.modules.visit.VisitApi visitApi = mock(vn.edu.usth.hanoilens.modules.visit.VisitApi.class);

        Photo processingPhoto = new Photo(processingPhotoId, userId, visitId, destinationId, null,
                "s3://hanoilens-media/originals/pending.jpg", Instant.now(), "DESTINATION", Photo.STATUS_PROCESSING);
        when(photoRepo.findByIdAndUserId(processingPhotoId, userId)).thenReturn(Optional.of(processingPhoto));
        when(destinationApi.findLandmark(landmarkId)).thenReturn(Optional.of(
                new LandmarkRef(landmarkId, destinationId, "Đoan Môn", true)));
        when(destinationApi.findPublishedDestinationIdsNear(21.0352, 105.8403, 500, 20))
                .thenReturn(List.of(destinationId));
        when(visitApi.startOrReuseVisitByRecognition(eq(userId), eq(destinationId), eq(landmarkId), any(), eq("DESTINATION")))
                .thenReturn(new vn.edu.usth.hanoilens.modules.visit.VisitApi.HeritageUnlockResult(
                        visitId, destinationId, "Hoàng thành Thăng Long", true, "https://example.com/stamp.png"));

        AiProperties aiProps = new AiProperties(aiBaseUrl, Duration.ofSeconds(3), Duration.ofSeconds(5),
                0.75, 4, 10, Duration.ofMinutes(1), 15);
        LandmarkRecognitionService service = new LandmarkRecognitionService(
                photoRepo, storage, destinationApi, new HttpVisionInferenceClient(aiProps, mapper),
                aiProps, new MediaProperties(), jdbc, visitApi);

        Object controller = instantiatePackageController(
                "vn.edu.usth.hanoilens.modules.media.controller.LandmarkRecognitionController",
                new Class<?>[]{LandmarkRecognitionService.class, AiRateLimiter.class},
                new Object[]{service, new AiRateLimiter(aiProps)});

        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AiExceptionHandler(), new GlobalExceptionHandler())
                .setCustomArgumentResolvers(jwtResolver(userId))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .addFilters(new RequestIdFilter())
                .build();

        // 1. PROCESSING photo -> 422 PHOTO_NOT_READY
        mvc.perform(post("/v1/ai/recognize-landmark")
                        .header("Authorization", "Bearer test-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoId\":\"" + processingPhotoId + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("PHOTO_NOT_READY"));

        // 2. Standalone Camera GPS + Image Recognition unlock -> 200 RECOGNIZED with visitId & gpsConfirmed=true
        String imageBase64 = Base64.getEncoder().encodeToString(createJpegWithSimulatedGpsExifSegment());
        mvc.perform(post("/v1/ai/recognize-and-unlock-heritage")
                        .header("Authorization", "Bearer test-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "imageBase64": "%s",
                                  "latitude": 21.0352,
                                  "longitude": 105.8403,
                                  "locationPrecision": "DESTINATION"
                                }
                                """.formatted(imageBase64)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result").value("RECOGNIZED"))
                .andExpect(jsonPath("$.data.destinationId").value(destinationId.toString()))
                .andExpect(jsonPath("$.data.destinationName").value("Hoàng thành Thăng Long"))
                .andExpect(jsonPath("$.data.visitId").value(visitId.toString()))
                .andExpect(jsonPath("$.data.gpsConfirmed").value(true))
                .andExpect(jsonPath("$.data.newStamp").value(true));

        // Verify GPS coordinates were NEVER forwarded to AI runtime
        assertThat(capturedPayloads).hasSize(1);
        assertThat(capturedPayloads.get(0))
                .doesNotContain("21.0352")
                .doesNotContain("105.8403")
                .doesNotContain("GPSLatitude");
    }
}
