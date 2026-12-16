package vn.edu.usth.hanoilens.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;
import com.google.gson.GsonBuilder;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import vn.edu.usth.hanoilens.data.api.AuthApi;
import vn.edu.usth.hanoilens.data.api.TokenAuthenticator;
import vn.edu.usth.hanoilens.data.local.TokenManager;
import vn.edu.usth.hanoilens.data.model.AuthResponseDto;
import vn.edu.usth.hanoilens.data.model.UserProfileDto;
import vn.edu.usth.hanoilens.data.repository.AuthRepository;
import vn.edu.usth.hanoilens.data.repository.AuthRepository.AuthError;

/**
 * End-to-end JVM tests for T12: Keystore-backed TokenManager contract, OkHttp TokenAuthenticator
 * automatic 401 refresh rotation & session-expiry notification, and AuthRepository login/register/logout/error parsing.
 */
public class AuthFlowUnitTest {

    private ServerSocket serverSocket;
    private ExecutorService serverPool;
    private String baseUrl;
    private InMemorySharedPreferences backingPrefs;
    private TokenManager tokenManager;
    private AtomicBoolean sessionExpiredFired;
    private AuthRepository repository;

    private final AtomicReference<String> validAccessToken = new AtomicReference<>("access-v1");
    private final AtomicReference<String> validRefreshToken = new AtomicReference<>("refresh-v1");
    private final AtomicInteger refreshCalls = new AtomicInteger(0);
    private final AtomicInteger nextLoginStatus = new AtomicInteger(200);
    private final AtomicInteger nextRegisterStatus = new AtomicInteger(201);

    @Before
    public void setUp() throws Exception {
        backingPrefs = new InMemorySharedPreferences();
        tokenManager = new TokenManager(backingPrefs);
        sessionExpiredFired = new AtomicBoolean(false);
        refreshCalls.set(0);
        nextLoginStatus.set(200);
        nextRegisterStatus.set(201);
        validAccessToken.set("access-v1");
        validRefreshToken.set("refresh-v1");

        serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        baseUrl = "http://127.0.0.1:" + serverSocket.getLocalPort() + "/v1/";
        serverPool = Executors.newCachedThreadPool();
        serverPool.execute(this::acceptLoop);

        Interceptor authInterceptor = chain -> {
            Request original = chain.request();
            Request.Builder builder = original.newBuilder()
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .header("Connection", "close");
            String path = original.url().encodedPath();
            boolean publicAuth = path.endsWith("/auth/login")
                    || path.endsWith("/auth/register")
                    || path.endsWith("/auth/refresh");
            if (!publicAuth) {
                String token = tokenManager.getAccessToken();
                if (token != null && !token.isEmpty()) {
                    builder.header("Authorization", "Bearer " + token);
                }
            }
            return chain.proceed(builder.build());
        };

        OkHttpClient okHttp = new OkHttpClient.Builder()
                .addInterceptor(authInterceptor)
                .authenticator(new TokenAuthenticator(
                        tokenManager, baseUrl, () -> sessionExpiredFired.set(true)))
                .build();

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(okHttp)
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
                final Socket client = serverSocket.accept();
                serverPool.execute(() -> handleConnection(client));
            } catch (IOException ignored) {
                break;
            }
        }
    }

    private void handleConnection(Socket socket) {
        try (Socket s = socket) {
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            String requestLine = reader.readLine();
            if (requestLine == null || requestLine.isEmpty()) {
                return;
            }
            String[] parts = requestLine.split(" ");
            String path = parts.length > 1 ? parts[1] : "/";

            Map<String, String> headers = new HashMap<>();
            int contentLength = 0;
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String k = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    String v = line.substring(colon + 1).trim();
                    headers.put(k, v);
                    if ("content-length".equals(k)) {
                        contentLength = Integer.parseInt(v);
                    }
                }
            }
            char[] bodyChars = new char[contentLength];
            int readTotal = 0;
            while (readTotal < contentLength) {
                int r = reader.read(bodyChars, readTotal, contentLength - readTotal);
                if (r < 0) break;
                readTotal += r;
            }
            String body = new String(bodyChars, 0, readTotal);

            OutputStream out = s.getOutputStream();
            if (path.endsWith("/v1/auth/register")) {
                int status = nextRegisterStatus.get();
                if (status == 422) {
                    writeHttp(out, 422,
                            "{\"error\":{\"code\":\"VALIDATION_ERROR\",\"message\":\"Invalid registration fields\","
                                    + "\"requestId\":\"req-reg-422\","
                                    + "\"details\":[{\"field\":\"password\",\"reason\":\"size must be between 10 and 128\"}]}}",
                            Collections.singletonMap("X-Request-Id", "req-reg-422"));
                } else {
                    writeHttp(out, 201,
                            "{\"data\":{\"id\":\"0193b6a0-0000-7000-8000-000000000099\","
                                    + "\"displayName\":\"Tiep Le\",\"email\":\"tiep@usth.edu.vn\","
                                    + "\"locale\":\"vi\",\"defaultLocationPrecision\":\"DESTINATION\","
                                    + "\"autoJourneyAlbum\":true}}",
                            Collections.emptyMap());
                }
            } else if (path.endsWith("/v1/auth/login")) {
                int status = nextLoginStatus.get();
                if (status == 401) {
                    writeHttp(out, 401,
                            "{\"error\":{\"code\":\"INVALID_CREDENTIALS\",\"message\":\"Email or password is incorrect.\"}}",
                            Collections.emptyMap());
                } else if (status == 429) {
                    writeHttp(out, 429,
                            "{\"error\":{\"code\":\"RATE_LIMITED\",\"message\":\"Too many login attempts.\"}}",
                            Collections.singletonMap("Retry-After", "120"));
                } else {
                    writeHttp(out, 200,
                            "{\"data\":{\"accessToken\":\"" + validAccessToken.get() + "\","
                                    + "\"refreshToken\":\"" + validRefreshToken.get() + "\","
                                    + "\"expiresAt\":\"2026-12-14T16:00:00Z\"}}",
                            Collections.emptyMap());
                }
            } else if (path.endsWith("/v1/auth/refresh")) {
                refreshCalls.incrementAndGet();
                if (!body.contains("\"" + validRefreshToken.get() + "\"")) {
                    writeHttp(out, 401,
                            "{\"error\":{\"code\":\"UNAUTHENTICATED\",\"message\":\"Refresh token revoked.\"}}",
                            Collections.emptyMap());
                } else {
                    validAccessToken.set("access-v2");
                    validRefreshToken.set("refresh-v2");
                    writeHttp(out, 200,
                            "{\"data\":{\"accessToken\":\"access-v2\","
                                    + "\"refreshToken\":\"refresh-v2\","
                                    + "\"expiresAt\":\"2026-12-14T17:00:00Z\"}}",
                            Collections.emptyMap());
                }
            } else if (path.endsWith("/v1/auth/logout")) {
                writeHttp(out, 204, "", Collections.emptyMap());
            } else if (path.endsWith("/v1/me")) {
                String authHeader = headers.get("authorization");
                if (!("Bearer " + validAccessToken.get()).equals(authHeader)) {
                    writeHttp(out, 401,
                            "{\"error\":{\"code\":\"UNAUTHENTICATED\",\"message\":\"Expired token\"}}",
                            Collections.singletonMap("WWW-Authenticate", "Bearer"));
                } else {
                    writeHttp(out, 200,
                            "{\"data\":{\"id\":\"0193b6a0-0000-7000-8000-000000000099\","
                                    + "\"displayName\":\"Tiep Le\",\"email\":\"tiep@usth.edu.vn\","
                                    + "\"locale\":\"vi\",\"defaultLocationPrecision\":\"DESTINATION\","
                                    + "\"autoJourneyAlbum\":true}}",
                            Collections.emptyMap());
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void writeHttp(
            OutputStream out, int status, String json, Map<String, String> extraHeaders)
            throws IOException {
        byte[] bodyBytes = json.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(status).append(" OK\r\n");
        sb.append("Connection: close\r\n");
        if (status != 204) {
            sb.append("Content-Type: application/json; charset=utf-8\r\n");
            sb.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
        }
        for (Map.Entry<String, String> entry : extraHeaders.entrySet()) {
            sb.append(entry.getKey()).append(": ").append(entry.getValue()).append("\r\n");
        }
        sb.append("\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        if (status != 204 && bodyBytes.length > 0) {
            out.write(bodyBytes);
        }
        out.flush();
    }

    @Test
    public void registerAndLoginKeepsAccessTokenInMemoryOnlyAndPersistsRefreshToken() {
        AtomicReference<UserProfileDto> created = new AtomicReference<>();
        repository.registerAndLogin("Tiep Le", "tiep@usth.edu.vn", "StrongPassword123!",
                new AuthRepository.CallbackResult<UserProfileDto>() {
                    @Override
                    public void onSuccess(UserProfileDto data) {
                        created.set(data);
                    }

                    @Override
                    public void onError(AuthError error) {
                        throw new AssertionError("Unexpected error: " + error.getCode());
                    }
                });

        assertNotNull(created.get());
        assertEquals("tiep@usth.edu.vn", created.get().getEmail());
        assertEquals("access-v1", tokenManager.getAccessToken());
        assertEquals("refresh-v1", tokenManager.getRefreshToken());
        // Access token must NEVER be persisted to SharedPreferences (ADR / SECURITY rule).
        assertFalse(backingPrefs.snapshot().containsValue("access-v1"));
        assertTrue(backingPrefs.snapshot().containsValue("refresh-v1"));
    }

    @Test
    public void expiredAccessTokenAutomaticallyRefreshesAndRotatesOnce() {
        tokenManager.saveTokens("stale-access-token", "refresh-v1", null);

        AtomicReference<UserProfileDto> profile = new AtomicReference<>();
        repository.fetchProfile(new AuthRepository.CallbackResult<UserProfileDto>() {
            @Override
            public void onSuccess(UserProfileDto data) {
                profile.set(data);
            }

            @Override
            public void onError(AuthError error) {
                throw new AssertionError("Expected auto-refresh to recover 401, got: " + error.getCode());
            }
        });

        assertNotNull(profile.get());
        assertEquals("Tiep Le", profile.get().getDisplayName());
        assertEquals(1, refreshCalls.get());
        assertEquals("access-v2", tokenManager.getAccessToken());
        assertEquals("refresh-v2", tokenManager.getRefreshToken());
        assertFalse(sessionExpiredFired.get());
    }

    @Test
    public void revokedRefreshTokenClearsKeystoreAndFiresSessionExpiredEvent() {
        tokenManager.saveTokens("stale-access-token", "revoked-refresh-token", null);

        AtomicReference<AuthError> failure = new AtomicReference<>();
        repository.fetchProfile(new AuthRepository.CallbackResult<UserProfileDto>() {
            @Override
            public void onSuccess(UserProfileDto data) {
                throw new AssertionError("Expected 401 failure when refresh token is revoked");
            }

            @Override
            public void onError(AuthError error) {
                failure.set(error);
            }
        });

        assertNotNull(failure.get());
        assertEquals(401, failure.get().getHttpStatus());
        assertTrue(sessionExpiredFired.get());
        assertNull(tokenManager.getAccessToken());
        assertNull(tokenManager.getRefreshToken());
    }

    @Test
    public void parsesValidationFieldDetailsAndRateLimitRetryAfterHeader() {
        nextRegisterStatus.set(422);
        AtomicReference<AuthError> regErr = new AtomicReference<>();
        repository.registerAndLogin("Tiep", "tiep@usth.edu.vn", "short12345",
                new AuthRepository.CallbackResult<UserProfileDto>() {
                    @Override
                    public void onSuccess(UserProfileDto data) {
                        throw new AssertionError("Expected 422");
                    }

                    @Override
                    public void onError(AuthError error) {
                        regErr.set(error);
                    }
                });

        assertNotNull(regErr.get());
        assertEquals(422, regErr.get().getHttpStatus());
        assertEquals("VALIDATION_ERROR", regErr.get().getCode());
        assertEquals("req-reg-422", regErr.get().getRequestId());
        assertTrue(regErr.get().getFieldErrors().containsKey("password"));

        nextLoginStatus.set(429);
        AtomicReference<AuthError> rateErr = new AtomicReference<>();
        repository.login("tiep@usth.edu.vn", "StrongPassword123!",
                new AuthRepository.CallbackResult<AuthResponseDto>() {
                    @Override
                    public void onSuccess(AuthResponseDto data) {
                        throw new AssertionError("Expected 429");
                    }

                    @Override
                    public void onError(AuthError error) {
                        rateErr.set(error);
                    }
                });

        assertNotNull(rateErr.get());
        assertEquals(429, rateErr.get().getHttpStatus());
        assertEquals(120, rateErr.get().getRetryAfterSeconds());
    }

    @Test
    public void logoutWipesBothMemoryAndPersistedTokens() {
        tokenManager.saveTokens("access-v1", "refresh-v1", "2026-12-14T16:00:00Z");
        AtomicBoolean completed = new AtomicBoolean(false);
        repository.logout(new AuthRepository.CallbackResult<Void>() {
            @Override
            public void onSuccess(Void data) {
                completed.set(true);
            }

            @Override
            public void onError(AuthError error) {
                throw new AssertionError("Logout should succeed locally");
            }
        });

        assertTrue(completed.get());
        assertFalse(tokenManager.hasAccessToken());
        assertFalse(tokenManager.hasRefreshToken());
        assertTrue(backingPrefs.snapshot().isEmpty());
    }

    /** Minimal pure-Java {@link SharedPreferences} test double for JVM unit tests. */
    private static final class InMemorySharedPreferences implements SharedPreferences {
        private final Map<String, Object> map = new HashMap<>();

        synchronized Map<String, Object> snapshot() {
            return new HashMap<>(map);
        }

        @Override
        public synchronized Map<String, ?> getAll() {
            return new HashMap<>(map);
        }

        @Override
        public synchronized String getString(String key, String defValue) {
            Object v = map.get(key);
            return v instanceof String ? (String) v : defValue;
        }

        @Override
        @SuppressWarnings("unchecked")
        public synchronized Set<String> getStringSet(String key, Set<String> defValues) {
            Object v = map.get(key);
            return v instanceof Set ? (Set<String>) v : defValues;
        }

        @Override
        public synchronized int getInt(String key, int defValue) {
            Object v = map.get(key);
            return v instanceof Integer ? (Integer) v : defValue;
        }

        @Override
        public synchronized long getLong(String key, long defValue) {
            Object v = map.get(key);
            return v instanceof Long ? (Long) v : defValue;
        }

        @Override
        public synchronized float getFloat(String key, float defValue) {
            Object v = map.get(key);
            return v instanceof Float ? (Float) v : defValue;
        }

        @Override
        public synchronized boolean getBoolean(String key, boolean defValue) {
            Object v = map.get(key);
            return v instanceof Boolean ? (Boolean) v : defValue;
        }

        @Override
        public synchronized boolean contains(String key) {
            return map.containsKey(key);
        }

        @Override
        public Editor edit() {
            return new InMemoryEditor();
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        }

        @Override
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        }

        private final class InMemoryEditor implements Editor {
            private final Map<String, Object> pending = new HashMap<>();
            private boolean clearAll = false;

            @Override
            public Editor putString(String key, String value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor putStringSet(String key, Set<String> values) {
                pending.put(key, values);
                return this;
            }

            @Override
            public Editor putInt(String key, int value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor putLong(String key, long value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor putFloat(String key, float value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor putBoolean(String key, boolean value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor remove(String key) {
                pending.put(key, null);
                return this;
            }

            @Override
            public Editor clear() {
                clearAll = true;
                return this;
            }

            @Override
            public boolean commit() {
                apply();
                return true;
            }

            @Override
            public void apply() {
                synchronized (InMemorySharedPreferences.this) {
                    if (clearAll) {
                        map.clear();
                    }
                    for (Map.Entry<String, Object> e : pending.entrySet()) {
                        if (e.getValue() == null) {
                            map.remove(e.getKey());
                        } else {
                            map.put(e.getKey(), e.getValue());
                        }
                    }
                }
            }
        }
    }
}
