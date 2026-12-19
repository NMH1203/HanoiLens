package vn.edu.usth.hanoilens.system;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.google.gson.GsonBuilder;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import vn.edu.usth.hanoilens.data.api.MediaApi;
import vn.edu.usth.hanoilens.data.local.PendingUploadDao;
import vn.edu.usth.hanoilens.data.local.PendingUploadEntity;
import vn.edu.usth.hanoilens.data.repository.OfflineUploadQueueManager;
import vn.edu.usth.hanoilens.util.ThemeModeManager;

/**
 * Unit tests for T55:
 * <ul>
 *   <li>100% token parity between Light ({@code values/colors.xml}) and Dark ({@code values-night/colors.xml}) palettes</li>
 *   <li>{@link ThemeModeManager} mode persistence normalization</li>
 *   <li>Privacy guard verifying {@link PendingUploadEntity} and {@link OfflineUploadQueueManager} never persist GPS coordinates or log presigned URLs</li>
 *   <li>End-to-end offline photo upload queueing, reconnection draining, expired presigned URL recovery (B10), and B7/B8 validation</li>
 * </ul>
 */
public class SystemStatesAndUploadQueueUnitTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private ServerSocket serverSocket;
    private ExecutorService serverPool;
    private String baseUrl;
    private InMemoryPendingUploadDao dao;
    private OfflineUploadQueueManager queueManager;

    private final AtomicBoolean simulateOffline = new AtomicBoolean(false);
    private final AtomicBoolean simulateUnauthorized = new AtomicBoolean(false);
    private final AtomicBoolean failFirstPutAsExpired = new AtomicBoolean(false);
    private final AtomicInteger createSessionCount = new AtomicInteger(0);
    private final AtomicInteger putBytesReceived = new AtomicInteger(0);

    @Before
    public void setUp() throws Exception {
        simulateOffline.set(false);
        simulateUnauthorized.set(false);
        failFirstPutAsExpired.set(false);
        createSessionCount.set(0);
        putBytesReceived.set(0);

        serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        int port = serverSocket.getLocalPort();
        baseUrl = "http://127.0.0.1:" + port + "/v1/";
        serverPool = Executors.newCachedThreadPool();
        serverPool.execute(this::acceptLoop);

        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    if (simulateOffline.get()) {
                        throw new IOException("Simulated offline network");
                    }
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

        dao = new InMemoryPendingUploadDao();
        queueManager = new OfflineUploadQueueManager(
                dao, retrofit.create(MediaApi.class), client, Runnable::run);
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
                final Socket s = serverSocket.accept();
                serverPool.execute(() -> handleConnection(s));
            } catch (IOException ignored) {
                break;
            }
        }
    }

    private void handleConnection(Socket socket) {
        try (Socket s = socket) {
            InputStream in = s.getInputStream();
            String requestLine = readAsciiLine(in);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            String method = parts[0];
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
            byte[] body = new byte[contentLength];
            int read = 0;
            while (read < contentLength) {
                int r = in.read(body, read, contentLength - read);
                if (r < 0) break;
                read += r;
            }

            OutputStream out = s.getOutputStream();
            if ("POST".equals(method) && path.endsWith("/v1/media/uploads")) {
                int n = createSessionCount.incrementAndGet();
                if (simulateUnauthorized.get()) {
                    writeHttp(out, 401,
                            "{\"error\":{\"code\":\"UNAUTHENTICATED\",\"message\":\"Session expired.\"}}",
                            null);
                    return;
                }
                String uploadUrl = "http://127.0.0.1:" + serverSocket.getLocalPort() + "/s3-put/upl-" + n;
                writeHttp(out, 201,
                        "{\"data\":{\"uploadId\":\"upl-" + n + "\",\"uploadUrl\":\"" + uploadUrl + "\","
                                + "\"method\":\"PUT\",\"requiredHeaders\":{\"Content-Type\":\"image/jpeg\"},"
                                + "\"expiresAt\":\"2026-12-14T16:00:00Z\"}}",
                        null);
            } else if ("PUT".equals(method) && path.startsWith("/s3-put/")) {
                if (failFirstPutAsExpired.compareAndSet(true, false)) {
                    writeHttp(out, 403, "<Error>Request has expired</Error>", null);
                } else {
                    putBytesReceived.set(read);
                    writeHttp(out, 200, "", "\"etag-123\"");
                }
            } else if ("POST".equals(method) && path.contains("/v1/media/uploads/") && path.endsWith("/complete")) {
                writeHttp(out, 202,
                        "{\"data\":{\"id\":\"photo-server-01\",\"status\":\"PROCESSING\"}}",
                        null);
            }
        } catch (Exception ignored) {
        }
    }

    private static String readAsciiLine(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') baos.write(b);
        }
        if (b == -1 && baos.size() == 0) return null;
        return baos.toString(StandardCharsets.US_ASCII.name());
    }

    private static void writeHttp(OutputStream out, int status, String body, String etag)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(status).append(" OK\r\n");
        sb.append("Connection: close\r\n");
        sb.append("Content-Type: application/json; charset=utf-8\r\n");
        sb.append("Content-Length: ").append(bytes.length).append("\r\n");
        if (etag != null) {
            sb.append("ETag: ").append(etag).append("\r\n");
        }
        sb.append("\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        if (bytes.length > 0) {
            out.write(bytes);
        }
        out.flush();
    }

    @Test
    public void darkModePaletteCoversEveryLightModeColorToken() throws IOException {
        Set<String> lightTokens = extractColorNames(Paths.get("src/main/res/values/colors.xml"));
        Set<String> darkTokens = extractColorNames(Paths.get("src/main/res/values-night/colors.xml"));
        assertFalse(lightTokens.isEmpty());
        for (String token : lightTokens) {
            assertTrue("Dark mode values-night/colors.xml is missing token: " + token,
                    darkTokens.contains(token));
        }
    }

    @Test
    public void themeModeManagerMapsModesDeterministically() {
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                ThemeModeManager.toNightModeInt("SYSTEM"));
        assertEquals(AppCompatDelegate.MODE_NIGHT_NO,
                ThemeModeManager.toNightModeInt("LIGHT"));
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES,
                ThemeModeManager.toNightModeInt("DARK"));
        assertEquals(ThemeModeManager.MODE_SYSTEM, ThemeModeManager.normalizeMode(null));
    }

    @Test
    public void uploadQueuePersistsZeroCoordinatesAndNeverLogsPresignedUrls() throws IOException {
        for (Field f : PendingUploadEntity.class.getDeclaredFields()) {
            String name = f.getName().toLowerCase(Locale.ROOT);
            assertFalse("PendingUploadEntity must never persist latitude: " + f, name.contains("lat"));
            assertFalse("PendingUploadEntity must never persist longitude: " + f,
                    name.contains("lng") || name.contains("lon"));
            assertFalse("PendingUploadEntity must never persist GPS coordinates: " + f,
                    name.contains("gps") || name.contains("coord"));
        }
        String managerSource = new String(
                Files.readAllBytes(Paths.get(
                        "src/main/java/vn/edu/usth/hanoilens/data/repository/OfflineUploadQueueManager.java")),
                StandardCharsets.UTF_8);
        assertFalse("OfflineUploadQueueManager must not use android.util.Log",
                managerSource.contains("android.util.Log"));
    }

    @Test
    public void offlineQueuedPhotoDrainsWhenOnlineAndRecoversExpiredPresignedUrl() throws Exception {
        File jpeg = tempFolder.newFile("capture.jpg");
        byte[] sample = new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
        try (FileOutputStream fos = new FileOutputStream(jpeg)) {
            fos.write(sample);
        }

        // 1. Capture while offline -> stays QUEUED in Room
        simulateOffline.set(true);
        PendingUploadEntity queued = queueManager.enqueuePhoto(
                jpeg, "visit-123", "dest-van-mieu", "image/jpeg",
                "2026-12-14T15:00:00Z", "DESTINATION");

        PendingUploadEntity storedOffline = dao.findById(queued.getLocalId());
        assertNotNull(storedOffline);
        assertEquals(PendingUploadEntity.STATUS_QUEUED, storedOffline.getStatus());
        assertEquals(44, storedOffline.getSha256Base64().length());
        assertEquals(1, storedOffline.getRetryCount());

        // 2. Network reconnects, and first presigned URL happens to be expired (403 -> B10 recovery)
        simulateOffline.set(false);
        failFirstPutAsExpired.set(true);
        queueManager.drainQueueSync();

        PendingUploadEntity completed = dao.findById(queued.getLocalId());
        assertNotNull(completed);
        assertEquals(PendingUploadEntity.STATUS_PROCESSING, completed.getStatus());
        assertEquals("photo-server-01", completed.getRemotePhotoId());
        assertEquals(2, createSessionCount.get());
        assertEquals(sample.length, putBytesReceived.get());

        // 3. Unsupported MIME type (B8) fails immediately without network call
        PendingUploadEntity badMime = queueManager.enqueuePhoto(
                jpeg, "visit-123", null, "image/gif", null, "NONE");
        assertEquals(PendingUploadEntity.STATUS_FAILED, badMime.getStatus());
        assertEquals(OfflineUploadQueueManager.ERROR_UNSUPPORTED_MEDIA_TYPE, badMime.getErrorCode());
    }

    @Test
    public void unauthorizedDrainKeepsQueuedPhotosAndPausesUntilRelogin() throws Exception {
        File jpeg1 = tempFolder.newFile("capture1.jpg");
        File jpeg2 = tempFolder.newFile("capture2.jpg");
        byte[] sample = new byte[]{1, 2, 3, 4, 5, 6, 7, 8};
        try (FileOutputStream fos = new FileOutputStream(jpeg1)) {
            fos.write(sample);
        }
        try (FileOutputStream fos = new FileOutputStream(jpeg2)) {
            fos.write(sample);
        }

        // Queue two photos while offline
        simulateOffline.set(true);
        PendingUploadEntity first = queueManager.enqueuePhoto(
                jpeg1, "visit-123", "dest-van-mieu", "image/jpeg",
                "2026-12-14T15:00:00Z", "DESTINATION");
        PendingUploadEntity second = queueManager.enqueuePhoto(
                jpeg2, "visit-123", "dest-van-mieu", "image/jpeg",
                "2026-12-14T15:01:00Z", "DESTINATION");

        // Cold-start drain hits 401 (expired session): must keep both QUEUED and stop after the first 401
        simulateOffline.set(false);
        simulateUnauthorized.set(true);
        queueManager.drainQueueSync();

        assertEquals(1, createSessionCount.get());
        assertEquals(PendingUploadEntity.STATUS_QUEUED, dao.findById(first.getLocalId()).getStatus());
        assertEquals(PendingUploadEntity.STATUS_QUEUED, dao.findById(second.getLocalId()).getStatus());

        // Once the user signs back in, the next drain uploads both queued photos cleanly
        simulateUnauthorized.set(false);
        queueManager.drainQueueSync();

        assertEquals(3, createSessionCount.get());
        assertEquals(PendingUploadEntity.STATUS_PROCESSING, dao.findById(first.getLocalId()).getStatus());
        assertEquals(PendingUploadEntity.STATUS_PROCESSING, dao.findById(second.getLocalId()).getStatus());
    }

    private static Set<String> extractColorNames(Path xmlPath) throws IOException {
        String xml = new String(Files.readAllBytes(xmlPath), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("<color\\s+name=\"([^\"]+)\"").matcher(xml);
        Set<String> names = new HashSet<>();
        while (m.find()) {
            names.add(m.group(1));
        }
        return names;
    }

    private static final class InMemoryPendingUploadDao implements PendingUploadDao {
        private final Map<String, PendingUploadEntity> rows = new LinkedHashMap<>();

        @Override
        public synchronized void upsert(PendingUploadEntity entity) {
            rows.put(entity.getLocalId(), entity);
        }

        @Override
        public synchronized void update(PendingUploadEntity entity) {
            rows.put(entity.getLocalId(), entity);
        }

        @Override
        public synchronized List<PendingUploadEntity> listResumableFifo() {
            List<PendingUploadEntity> list = new ArrayList<>();
            for (PendingUploadEntity e : rows.values()) {
                if (PendingUploadEntity.STATUS_QUEUED.equals(e.getStatus())
                        || PendingUploadEntity.STATUS_UPLOADING.equals(e.getStatus())) {
                    list.add(e);
                }
            }
            list.sort(Comparator.comparingLong(PendingUploadEntity::getCreatedAtMs));
            return list;
        }

        @Override
        public synchronized PendingUploadEntity findById(String localId) {
            return rows.get(localId);
        }

        @Override
        public LiveData<List<PendingUploadEntity>> observeByVisit(String visitId) {
            return new MutableLiveData<>(new ArrayList<>());
        }

        @Override
        public LiveData<List<PendingUploadEntity>> observeAll() {
            return new MutableLiveData<>(new ArrayList<>(rows.values()));
        }

        @Override
        public synchronized void deleteById(String localId) {
            rows.remove(localId);
        }

        @Override
        public synchronized void deleteCompleted() {
            rows.values().removeIf(e -> PendingUploadEntity.STATUS_READY.equals(e.getStatus()));
        }
    }
}
