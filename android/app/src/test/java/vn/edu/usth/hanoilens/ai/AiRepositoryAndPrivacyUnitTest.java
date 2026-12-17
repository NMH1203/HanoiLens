package vn.edu.usth.hanoilens.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.GsonBuilder;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import vn.edu.usth.hanoilens.data.api.AiApi;
import vn.edu.usth.hanoilens.data.model.LandmarkDetailDto;
import vn.edu.usth.hanoilens.data.model.QaAnswerDto;
import vn.edu.usth.hanoilens.data.model.QaRequestDto;
import vn.edu.usth.hanoilens.data.model.RecognitionResultDto;
import vn.edu.usth.hanoilens.data.model.RecognizeLandmarkRequestDto;
import vn.edu.usth.hanoilens.data.model.UnlockLandmarkResponseDto;
import vn.edu.usth.hanoilens.data.repository.AiRepository;
import vn.edu.usth.hanoilens.data.repository.AiRepository.AiError;

/**
 * Unit tests for T37: landmark recognition, landmark unlocking, historical RAG Q&amp;A scoping,
 * 503/429/422 error handling, confidence tiering, and coordinate-free AI payload privacy.
 */
public class AiRepositoryAndPrivacyUnitTest {

    private ServerSocket serverSocket;
    private ExecutorService serverPool;
    private AiRepository repository;

    private final AtomicInteger nextRecognitionMode = new AtomicInteger(0); // 0=RECOGNIZED, 1=UNKNOWN, 2=503
    private final AtomicInteger nextQaMode = new AtomicInteger(0); // 0=200, 1=422 LANDMARK_LOCKED, 2=429, 3=503
    private final AtomicReference<String> lastQaRequestBody = new AtomicReference<>("");

    @Before
    public void setUp() throws Exception {
        nextRecognitionMode.set(0);
        nextQaMode.set(0);
        lastQaRequestBody.set("");

        serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        String baseUrl = "http://127.0.0.1:" + serverSocket.getLocalPort() + "/v1/";
        serverPool = Executors.newCachedThreadPool();
        serverPool.execute(this::acceptLoop);

        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    Request req = chain.request().newBuilder()
                            .header("Connection", "close")
                            .build();
                    return chain.proceed(req);
                })
                .build();

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create(new GsonBuilder().create()))
                .build();

        repository = new AiRepository(retrofit.create(AiApi.class));
    }

    @After
    public void tearDown() throws Exception {
        if (serverSocket != null && !serverSocket.isClosed()) {
            serverSocket.close();
        }
        if (serverPool != null) {
            serverPool.shutdownNow();
        }
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                final Socket client = serverSocket.accept();
                serverPool.execute(() -> handleConnection(client));
            } catch (IOException ignored) {
                break;
            }
        }
    }

    private void handleConnection(Socket socket) {
        try (Socket s = socket) {
            java.io.InputStream in = s.getInputStream();
            String requestLine = readAsciiLine(in);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            String path = parts.length > 1 ? parts[1] : "/";

            int contentLength = 0;
            String line;
            while ((line = readAsciiLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String k = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    if ("content-length".equals(k)) {
                        contentLength = Integer.parseInt(line.substring(colon + 1).trim());
                    }
                }
            }
            byte[] buf = new byte[contentLength];
            int total = 0;
            while (total < contentLength) {
                int r = in.read(buf, total, contentLength - total);
                if (r < 0) break;
                total += r;
            }
            String body = new String(buf, 0, total, StandardCharsets.UTF_8);
            OutputStream out = s.getOutputStream();

            if (path.endsWith("/v1/ai/recognize-landmark")) {
                int mode = nextRecognitionMode.get();
                if (mode == 1) {
                    writeHttp(out, 200,
                            "{\"data\":{\"id\":\"rec-unknown\",\"landmarkId\":null,\"confidence\":0.31,\"result\":\"UNKNOWN\"}}",
                            Collections.emptyMap());
                } else if (mode == 2) {
                    writeHttp(out, 503,
                            "{\"error\":{\"code\":\"AI_UNAVAILABLE\",\"message\":\"Vision model down\"}}",
                            Collections.emptyMap());
                } else {
                    writeHttp(out, 200,
                            "{\"data\":{\"id\":\"rec-001\",\"landmarkId\":\"lmk-khue-van-cac\",\"confidence\":0.92,\"result\":\"RECOGNIZED\"}}",
                            Collections.emptyMap());
                }
            } else if (path.contains("/v1/visits/") && path.contains("/landmarks/")) {
                writeHttp(out, 201,
                        "{\"data\":{\"landmark\":{\"id\":\"lmk-khue-van-cac\",\"destinationId\":\"dest-van-mieu\","
                                + "\"name\":\"Khuê Văn Các\",\"summary\":\"Biểu tượng văn hiến Hà Nội.\","
                                + "\"description\":\"Xây dựng năm 1805.\",\"isCheckpoint\":true},"
                                + "\"stampCollected\":{\"id\":\"st-kvc\",\"name\":\"Tem Khuê Văn Các\"}}}",
                        Collections.emptyMap());
            } else if (path.contains("/v1/landmarks/")) {
                writeHttp(out, 200,
                        "{\"data\":{\"id\":\"lmk-khue-van-cac\",\"destinationId\":\"dest-van-mieu\","
                                + "\"name\":\"Khuê Văn Các\",\"summary\":\"Biểu tượng văn hiến Hà Nội.\","
                                + "\"description\":\"Xây dựng năm 1805.\",\"isCheckpoint\":true}}",
                        Collections.emptyMap());
            } else if (path.endsWith("/v1/ai/qa")) {
                lastQaRequestBody.set(body);
                int mode = nextQaMode.get();
                if (mode == 1) {
                    writeHttp(out, 422,
                            "{\"error\":{\"code\":\"LANDMARK_LOCKED\",\"message\":\"Landmark must be unlocked first.\"}}",
                            Collections.emptyMap());
                } else if (mode == 2) {
                    writeHttp(out, 429,
                            "{\"error\":{\"code\":\"RATE_LIMITED\",\"message\":\"Slow down\"}}",
                            Collections.singletonMap("Retry-After", "45"));
                } else if (mode == 3) {
                    writeHttp(out, 503,
                            "{\"error\":{\"code\":\"AI_UNAVAILABLE\",\"message\":\"RAG runtime unavailable\"}}",
                            Collections.emptyMap());
                } else {
                    writeHttp(out, 200,
                            "{\"data\":{\"answer\":\"Văn Miếu được xây dựng năm 1070 dưới thời vua Lý Thánh Tông.\","
                                    + "\"isAiGenerated\":true,\"generatedAt\":\"2026-12-14T15:00:00Z\","
                                    + "\"sources\":[{\"title\":\"Trung tâm Hoạt động VHKH Văn Miếu\",\"url\":\"https://vanmieu.gov.vn\"}]}}",
                            Collections.emptyMap());
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static String readAsciiLine(java.io.InputStream in) throws IOException {
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                baos.write(b);
            }
        }
        if (b == -1 && baos.size() == 0) {
            return null;
        }
        return baos.toString(StandardCharsets.US_ASCII.name());
    }

    private static void writeHttp(
            OutputStream out, int status, String json, Map<String, String> extraHeaders)
            throws IOException {
        byte[] bodyBytes = json.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(status).append(" OK\r\n");
        sb.append("Connection: close\r\n");
        sb.append("Content-Type: application/json; charset=utf-8\r\n");
        sb.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
        for (Map.Entry<String, String> e : extraHeaders.entrySet()) {
            sb.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
        }
        sb.append("\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        out.write(bodyBytes);
        out.flush();
    }

    @Test
    public void recognizesUnlocksAndLoadsLandmarkCulturalDetails() {
        AtomicReference<RecognitionResultDto> recRef = new AtomicReference<>();
        repository.recognizeLandmark("photo-01", new AiRepository.CallbackResult<RecognitionResultDto>() {
            @Override
            public void onSuccess(RecognitionResultDto data) {
                recRef.set(data);
            }

            @Override
            public void onError(AiError error) {
                throw new AssertionError("Unexpected error: " + error.getCode());
            }
        });

        assertNotNull(recRef.get());
        assertTrue(recRef.get().isRecognized());
        assertEquals("rec-001", recRef.get().getId());
        assertEquals("lmk-khue-van-cac", recRef.get().getLandmarkId());
        assertEquals("HIGH", AiRepository.confidenceTierKey(recRef.get().getConfidence()));
        assertEquals("MEDIUM", AiRepository.confidenceTierKey(0.72));
        assertEquals("LOW", AiRepository.confidenceTierKey(0.40));

        AtomicReference<UnlockLandmarkResponseDto> unlockRef = new AtomicReference<>();
        repository.unlockVisitLandmark("visit-01", "lmk-khue-van-cac", "rec-001",
                new AiRepository.CallbackResult<UnlockLandmarkResponseDto>() {
                    @Override
                    public void onSuccess(UnlockLandmarkResponseDto data) {
                        unlockRef.set(data);
                    }

                    @Override
                    public void onError(AiError error) {
                        throw new AssertionError("Expected unlock success");
                    }
                });

        assertNotNull(unlockRef.get());
        assertNotNull(unlockRef.get().getLandmark());
        assertEquals("Khuê Văn Các", unlockRef.get().getLandmark().getName());
        assertNotNull(unlockRef.get().getStampCollected());

        nextRecognitionMode.set(1);
        AtomicReference<RecognitionResultDto> unknownRef = new AtomicReference<>();
        repository.recognizeLandmark("photo-02", new AiRepository.CallbackResult<RecognitionResultDto>() {
            @Override
            public void onSuccess(RecognitionResultDto data) {
                unknownRef.set(data);
            }

            @Override
            public void onError(AiError error) {
                throw new AssertionError("UNKNOWN is still HTTP 200");
            }
        });
        assertNotNull(unknownRef.get());
        assertFalse(unknownRef.get().isRecognized());
        assertNull(unknownRef.get().getLandmarkId());
    }

    @Test
    public void ragQaSupportsPreviewScopeLandmarkScopeAndErrorStates() {
        // 1. Heritage preview scope (no landmarkId)
        AtomicReference<QaAnswerDto> answerRef = new AtomicReference<>();
        repository.askQuestion("dest-van-mieu", null, "Văn Miếu xây dựng năm nào?", "vi-VN",
                new AiRepository.CallbackResult<QaAnswerDto>() {
                    @Override
                    public void onSuccess(QaAnswerDto data) {
                        answerRef.set(data);
                    }

                    @Override
                    public void onError(AiError error) {
                        throw new AssertionError("Expected 200");
                    }
                });

        assertNotNull(answerRef.get());
        assertTrue(answerRef.get().isAiGenerated());
        assertEquals(1, answerRef.get().getSources().size());
        assertEquals("https://vanmieu.gov.vn", answerRef.get().getSources().get(0).getUrl());
        assertFalse(lastQaRequestBody.get().contains("landmarkId"));

        // 2. Locked landmark -> 422 LANDMARK_LOCKED
        nextQaMode.set(1);
        AtomicReference<AiError> lockedErr = new AtomicReference<>();
        repository.askQuestion("dest-van-mieu", "lmk-locked", "Chi tiết?", "vi-VN",
                new AiRepository.CallbackResult<QaAnswerDto>() {
                    @Override
                    public void onSuccess(QaAnswerDto data) {
                        throw new AssertionError("Expected 422");
                    }

                    @Override
                    public void onError(AiError error) {
                        lockedErr.set(error);
                    }
                });
        assertNotNull(lockedErr.get());
        assertEquals(422, lockedErr.get().getHttpStatus());
        assertEquals("LANDMARK_LOCKED", lockedErr.get().getCode());
        assertTrue(lastQaRequestBody.get().contains("\"landmarkId\":\"lmk-locked\""));

        // 3. Rate limited -> 429 + Retry-After
        nextQaMode.set(2);
        AtomicReference<AiError> rateErr = new AtomicReference<>();
        repository.askQuestion("dest-van-mieu", null, "Câu tiếp theo?", "vi-VN",
                new AiRepository.CallbackResult<QaAnswerDto>() {
                    @Override
                    public void onSuccess(QaAnswerDto data) {
                        throw new AssertionError("Expected 429");
                    }

                    @Override
                    public void onError(AiError error) {
                        rateErr.set(error);
                    }
                });
        assertNotNull(rateErr.get());
        assertTrue(rateErr.get().isRateLimited());
        assertEquals(45, rateErr.get().getRetryAfterSeconds());

        // 4. AI runtime down -> 503
        nextQaMode.set(3);
        AtomicReference<AiError> downErr = new AtomicReference<>();
        repository.askQuestion("dest-van-mieu", null, "Câu nữa?", "vi-VN",
                new AiRepository.CallbackResult<QaAnswerDto>() {
                    @Override
                    public void onSuccess(QaAnswerDto data) {
                        throw new AssertionError("Expected 503");
                    }

                    @Override
                    public void onError(AiError error) {
                        downErr.set(error);
                    }
                });
        assertNotNull(downErr.get());
        assertTrue(downErr.get().isAiUnavailable());
    }

    @Test
    public void aiRequestPayloadsContainZeroCoordinateFields() {
        for (Class<?> dtoClass : new Class<?>[]{RecognizeLandmarkRequestDto.class, QaRequestDto.class}) {
            for (Field f : dtoClass.getDeclaredFields()) {
                String name = f.getName().toLowerCase(Locale.ROOT);
                assertFalse("AI request DTO must not carry latitude: " + f,
                        name.contains("lat"));
                assertFalse("AI request DTO must not carry longitude: " + f,
                        name.contains("lng") || name.contains("lon"));
                assertFalse("AI request DTO must not carry coordinates/position: " + f,
                        name.contains("coord") || name.contains("position") || name.contains("gps"));
            }
        }
    }
}
