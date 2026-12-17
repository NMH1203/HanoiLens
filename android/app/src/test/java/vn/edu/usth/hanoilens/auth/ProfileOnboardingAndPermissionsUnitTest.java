package vn.edu.usth.hanoilens.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.content.SharedPreferences;
import com.google.gson.GsonBuilder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import vn.edu.usth.hanoilens.data.api.AuthApi;
import vn.edu.usth.hanoilens.data.local.TokenManager;
import vn.edu.usth.hanoilens.data.model.AuthResponseDto;
import vn.edu.usth.hanoilens.data.model.UpdateProfileRequestDto;
import vn.edu.usth.hanoilens.data.model.UserProfileDto;
import vn.edu.usth.hanoilens.data.repository.AuthRepository;
import vn.edu.usth.hanoilens.data.repository.AuthRepository.AuthError;
import vn.edu.usth.hanoilens.data.repository.AuthRepository.StampStats;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper.PermissionKind;

/**
 * Unit tests for T54: P01 Splash session refresh (offline retention vs 401 wipe), P41 stamp
 * collection stats ({@code GET /v1/me/stamps}), P42/P43 profile preferences ({@code PATCH /v1/me}),
 * and P44 permission rationale mappings.
 */
public class ProfileOnboardingAndPermissionsUnitTest {

    private ServerSocket serverSocket;
    private ExecutorService serverPool;
    private TokenManager tokenManager;
    private AuthRepository repository;

    private final AtomicBoolean simulateOffline = new AtomicBoolean(false);
    private final AtomicInteger refreshStatus = new AtomicInteger(200);
    private final AtomicReference<String> lastPatchBody = new AtomicReference<>("");

    @Before
    public void setUp() throws Exception {
        simulateOffline.set(false);
        refreshStatus.set(200);
        lastPatchBody.set("");
        tokenManager = new TokenManager(new MapPrefs());

        serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        String baseUrl = "http://127.0.0.1:" + serverSocket.getLocalPort() + "/v1/";
        serverPool = Executors.newCachedThreadPool();
        serverPool.execute(this::acceptLoop);

        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    if (simulateOffline.get()) {
                        throw new IOException("Offline");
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

        repository = new AuthRepository(retrofit.create(AuthApi.class), tokenManager);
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
            String reqLine = readAsciiLine(in);
            if (reqLine == null || reqLine.isEmpty()) return;
            String[] parts = reqLine.split(" ");
            String method = parts[0];
            String path = parts.length > 1 ? parts[1] : "/";

            int contentLength = 0;
            String line;
            while ((line = readAsciiLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0 && "content-length".equals(
                        line.substring(0, colon).trim().toLowerCase(Locale.ROOT))) {
                    contentLength = Integer.parseInt(line.substring(colon + 1).trim());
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

            if ("PATCH".equals(method) && path.endsWith("/v1/me")) {
                lastPatchBody.set(body);
                writeHttp(out, 200,
                        "{\"data\":{\"id\":\"u-01\",\"displayName\":\"Tiep Le\",\"email\":\"tiep@usth.edu.vn\","
                                + "\"locale\":\"en-US\",\"defaultLocationPrecision\":\"DISTRICT\","
                                + "\"autoJourneyAlbum\":false}}");
            } else if ("GET".equals(method) && path.endsWith("/v1/me/stamps")) {
                writeHttp(out, 200,
                        "{\"data\":["
                                + "{\"destination\":{\"id\":\"d1\",\"name\":\"Văn Miếu\"},"
                                + "\"heritageStamp\":{\"id\":\"hs1\",\"collected\":true},"
                                + "\"landmarkStamps\":[{\"id\":\"ls1\",\"collected\":true},{\"id\":\"ls2\",\"collected\":false}]},"
                                + "{\"destination\":{\"id\":\"d2\",\"name\":\"Hoàng Thành\"},"
                                + "\"heritageStamp\":{\"id\":\"hs2\",\"collected\":true},"
                                + "\"landmarkStamps\":[{\"id\":\"ls3\",\"collected\":true}]}"
                                + "]}");
            } else if ("POST".equals(method) && path.endsWith("/v1/auth/refresh")) {
                if (refreshStatus.get() == 401) {
                    writeHttp(out, 401, "{\"error\":{\"code\":\"UNAUTHENTICATED\",\"message\":\"Revoked\"}}");
                } else {
                    writeHttp(out, 200,
                            "{\"data\":{\"accessToken\":\"fresh-at\",\"refreshToken\":\"fresh-rt\","
                                    + "\"expiresAt\":\"2026-12-14T18:00:00Z\"}}");
                }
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

    private static void writeHttp(OutputStream out, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        String hdr = "HTTP/1.1 " + status + " OK\r\n"
                + "Connection: close\r\n"
                + "Content-Type: application/json; charset=utf-8\r\n"
                + "Content-Length: " + bytes.length + "\r\n\r\n";
        out.write(hdr.getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
        out.flush();
    }

    @Test
    public void patchMeUpdatesPrivacyPrecisionAutoAlbumAndLocale() {
        tokenManager.saveTokens("at-1", "rt-1", null);
        AtomicReference<UserProfileDto> updatedRef = new AtomicReference<>();

        repository.updateProfile(
                new UpdateProfileRequestDto(null, "en-US", "DISTRICT", Boolean.FALSE),
                new AuthRepository.CallbackResult<UserProfileDto>() {
                    @Override
                    public void onSuccess(UserProfileDto data) {
                        updatedRef.set(data);
                    }

                    @Override
                    public void onError(AuthError error) {
                        throw new AssertionError("Expected 200 on PATCH /me");
                    }
                });

        assertNotNull(updatedRef.get());
        assertEquals("DISTRICT", updatedRef.get().getDefaultLocationPrecision());
        assertFalse(updatedRef.get().isAutoJourneyAlbum());
        assertEquals("en-US", updatedRef.get().getLocale());
        assertTrue(lastPatchBody.get().contains("\"defaultLocationPrecision\":\"DISTRICT\""));
        assertTrue(lastPatchBody.get().contains("\"autoJourneyAlbum\":false"));
        assertFalse(lastPatchBody.get().contains("displayName"));
    }

    @Test
    public void fetchStampStatsAggregatesUnlockedHeritagesAndLandmarks() {
        tokenManager.saveTokens("at-1", "rt-1", null);
        AtomicReference<StampStats> statsRef = new AtomicReference<>();

        repository.fetchStampStats(new AuthRepository.CallbackResult<StampStats>() {
            @Override
            public void onSuccess(StampStats data) {
                statsRef.set(data);
            }

            @Override
            public void onError(AuthError error) {
                throw new AssertionError("Expected 200 on GET /me/stamps");
            }
        });

        assertNotNull(statsRef.get());
        assertEquals(2, statsRef.get().getUnlockedHeritages());
        assertEquals(2, statsRef.get().getUnlockedLandmarks());
        assertEquals(4, statsRef.get().getTotalStamps());
    }

    @Test
    public void splashRefreshPreservesStoredSessionOfflineAndClearsOn401() {
        tokenManager.saveTokens(null, "stored-rt", null);

        // 1. Offline launch -> keeps stored refresh token so P01 enters P06 with cached data (N1)
        simulateOffline.set(true);
        AtomicReference<AuthError> offlineErr = new AtomicReference<>();
        repository.refreshSession(new AuthRepository.CallbackResult<AuthResponseDto>() {
            @Override
            public void onSuccess(AuthResponseDto data) {
                throw new AssertionError("Expected NETWORK error");
            }

            @Override
            public void onError(AuthError error) {
                offlineErr.set(error);
            }
        });
        assertNotNull(offlineErr.get());
        assertEquals(0, offlineErr.get().getHttpStatus());
        assertTrue("Offline refresh must NOT wipe stored Keystore refresh token",
                tokenManager.hasRefreshToken());

        // 2. Online 401 revoked token -> clears stored refresh token so P01 routes to P02 Welcome
        simulateOffline.set(false);
        refreshStatus.set(401);
        repository.refreshSession(new AuthRepository.CallbackResult<AuthResponseDto>() {
            @Override
            public void onSuccess(AuthResponseDto data) {
                throw new AssertionError("Expected 401");
            }

            @Override
            public void onError(AuthError error) {
            }
        });
        assertFalse("401 refresh must wipe stored refresh token",
                tokenManager.hasRefreshToken());
    }

    @Test
    public void permissionRationaleHelperMapsForegroundLocationAndCamera() {
        assertEquals(Manifest.permission.ACCESS_FINE_LOCATION,
                PermissionRationaleHelper.androidPermissionFor(PermissionKind.LOCATION_FOREGROUND));
        assertEquals(Manifest.permission.CAMERA,
                PermissionRationaleHelper.androidPermissionFor(PermissionKind.CAMERA));
    }

    private static final class MapPrefs implements SharedPreferences {
        private final Map<String, Object> map = new HashMap<>();

        @Override
        public Map<String, ?> getAll() {
            return new HashMap<>(map);
        }

        @Override
        public String getString(String key, String defValue) {
            Object v = map.get(key);
            return v instanceof String ? (String) v : defValue;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Set<String> getStringSet(String key, Set<String> defValues) {
            Object v = map.get(key);
            return v instanceof Set ? (Set<String>) v : defValues;
        }

        @Override
        public int getInt(String key, int defValue) {
            return defValue;
        }

        @Override
        public long getLong(String key, long defValue) {
            return defValue;
        }

        @Override
        public float getFloat(String key, float defValue) {
            return defValue;
        }

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            return defValue;
        }

        @Override
        public boolean contains(String key) {
            return map.containsKey(key);
        }

        @Override
        public Editor edit() {
            return new Editor() {
                @Override
                public Editor putString(String key, String value) {
                    map.put(key, value);
                    return this;
                }

                @Override
                public Editor putStringSet(String key, Set<String> values) {
                    map.put(key, values);
                    return this;
                }

                @Override
                public Editor putInt(String key, int value) {
                    return this;
                }

                @Override
                public Editor putLong(String key, long value) {
                    return this;
                }

                @Override
                public Editor putFloat(String key, float value) {
                    return this;
                }

                @Override
                public Editor putBoolean(String key, boolean value) {
                    return this;
                }

                @Override
                public Editor remove(String key) {
                    map.remove(key);
                    return this;
                }

                @Override
                public Editor clear() {
                    map.clear();
                    return this;
                }

                @Override
                public boolean commit() {
                    return true;
                }

                @Override
                public void apply() {
                }
            };
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {
        }

        @Override
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {
        }
    }
}
