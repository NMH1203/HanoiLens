package vn.edu.usth.hanoilens.data.repository;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import okhttp3.ResponseBody;
import retrofit2.Response;
import vn.edu.usth.hanoilens.data.api.ApiClient;
import vn.edu.usth.hanoilens.data.api.AuthApi;
import vn.edu.usth.hanoilens.data.local.TokenManager;
import vn.edu.usth.hanoilens.data.model.ApiErrorResponse;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.AuthResponseDto;
import vn.edu.usth.hanoilens.data.model.LoginRequest;
import vn.edu.usth.hanoilens.data.model.RefreshTokenRequest;
import vn.edu.usth.hanoilens.data.model.RegisterRequest;
import vn.edu.usth.hanoilens.data.model.UpdateProfileRequestDto;
import vn.edu.usth.hanoilens.data.model.UserProfileDto;

/**
 * Authentication and current-user profile repository (T12 / T54).
 *
 * <p>Tokens are managed strictly through {@link TokenManager}: the short-lived access token lives
 * only in memory while the rotating refresh token is encrypted in Android Keystore-backed
 * {@code EncryptedSharedPreferences}. Credentials and tokens are never logged.
 */
public class AuthRepository {

    public interface CallbackResult<T> {
        void onSuccess(@Nullable T data);

        void onError(@NonNull AuthError error);
    }

    public static final class AuthError {
        private final int httpStatus;
        private final String code;
        private final String message;
        private final String requestId;
        private final int retryAfterSeconds;
        private final Map<String, String> fieldErrors;

        public AuthError(
                int httpStatus,
                @NonNull String code,
                @Nullable String message,
                @Nullable String requestId,
                int retryAfterSeconds,
                @Nullable Map<String, String> fieldErrors) {
            this.httpStatus = httpStatus;
            this.code = code;
            this.message = message;
            this.requestId = requestId;
            this.retryAfterSeconds = Math.max(0, retryAfterSeconds);
            this.fieldErrors = fieldErrors == null
                    ? Collections.emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(fieldErrors));
        }

        public static AuthError network() {
            return new AuthError(0, "NETWORK", null, null, 0, Collections.emptyMap());
        }

        public int getHttpStatus() {
            return httpStatus;
        }

        @NonNull
        public String getCode() {
            return code;
        }

        @Nullable
        public String getMessage() {
            return message;
        }

        @Nullable
        public String getRequestId() {
            return requestId;
        }

        public int getRetryAfterSeconds() {
            return retryAfterSeconds;
        }

        @NonNull
        public Map<String, String> getFieldErrors() {
            return fieldErrors;
        }
    }

    private final AuthApi authApi;
    private final TokenManager tokenManager;
    private final Executor ioExecutor;
    private final Executor callbackExecutor;
    private final Gson gson = new GsonBuilder().create();

    public AuthRepository(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        this.authApi = ApiClient.getClient(appContext).create(AuthApi.class);
        this.tokenManager = TokenManager.getInstance(appContext);
        this.ioExecutor = Executors.newSingleThreadExecutor();
        this.callbackExecutor = ContextCompat.getMainExecutor(appContext);
    }

    /** Test-friendly constructor executing synchronously on caller-supplied executors. */
    public AuthRepository(
            @NonNull AuthApi authApi,
            @NonNull TokenManager tokenManager,
            @NonNull Executor ioExecutor,
            @NonNull Executor callbackExecutor) {
        this.authApi = authApi;
        this.tokenManager = tokenManager;
        this.ioExecutor = ioExecutor;
        this.callbackExecutor = callbackExecutor;
    }

    public AuthRepository(@NonNull AuthApi authApi, @NonNull TokenManager tokenManager) {
        this(authApi, tokenManager, Runnable::run, Runnable::run);
    }

    public boolean hasSession() {
        return tokenManager.hasAccessToken() || tokenManager.hasRefreshToken();
    }

    public boolean hasRefreshToken() {
        return tokenManager.hasRefreshToken();
    }

    public void login(
            @NonNull String email,
            @NonNull String password,
            @NonNull CallbackResult<AuthResponseDto> callback) {
        final String normalizedEmail = email.trim();
        ioExecutor.execute(() -> {
            try {
                Response<ApiResponse<AuthResponseDto>> response =
                        authApi.login(new LoginRequest(normalizedEmail, password)).execute();
                if (!response.isSuccessful() || response.body() == null || response.body().getData() == null) {
                    AuthError err = parseError(response);
                    callbackExecutor.execute(() -> callback.onError(err));
                    return;
                }
                AuthResponseDto tokens = response.body().getData();
                tokenManager.saveTokens(
                        tokens.getAccessToken(), tokens.getRefreshToken(), tokens.getExpiresAt());
                callbackExecutor.execute(() -> callback.onSuccess(tokens));
            } catch (IOException e) {
                callbackExecutor.execute(() -> callback.onError(AuthError.network()));
            }
        });
    }

    /**
     * Registers a new account ({@code POST /v1/auth/register}) and immediately logs in
     * ({@code POST /v1/auth/login}) so tokens are ready in {@link TokenManager}.
     */
    public void registerAndLogin(
            @NonNull String displayName,
            @NonNull String email,
            @NonNull String password,
            @NonNull CallbackResult<UserProfileDto> callback) {
        final String trimmedName = displayName.trim();
        final String trimmedEmail = email.trim();
        ioExecutor.execute(() -> {
            try {
                Response<ApiResponse<UserProfileDto>> regResponse = authApi
                        .registerUser(new RegisterRequest(trimmedName, trimmedEmail, password))
                        .execute();
                if (!regResponse.isSuccessful()
                        || regResponse.body() == null
                        || regResponse.body().getData() == null) {
                    AuthError err = parseError(regResponse);
                    callbackExecutor.execute(() -> callback.onError(err));
                    return;
                }
                UserProfileDto createdUser = regResponse.body().getData();

                Response<ApiResponse<AuthResponseDto>> loginResponse =
                        authApi.login(new LoginRequest(trimmedEmail, password)).execute();
                if (loginResponse.isSuccessful()
                        && loginResponse.body() != null
                        && loginResponse.body().getData() != null) {
                    AuthResponseDto tokens = loginResponse.body().getData();
                    tokenManager.saveTokens(
                            tokens.getAccessToken(), tokens.getRefreshToken(), tokens.getExpiresAt());
                }
                callbackExecutor.execute(() -> callback.onSuccess(createdUser));
            } catch (IOException e) {
                callbackExecutor.execute(() -> callback.onError(AuthError.network()));
            }
        });
    }

    public void refreshSession(@NonNull CallbackResult<AuthResponseDto> callback) {
        ioExecutor.execute(() -> {
            String refreshToken = tokenManager.getRefreshToken();
            if (refreshToken == null || refreshToken.trim().isEmpty()) {
                callbackExecutor.execute(() -> callback.onError(
                        new AuthError(401, "NO_SESSION", null, null, 0, Collections.emptyMap())));
                return;
            }
            try {
                Response<ApiResponse<AuthResponseDto>> response =
                        authApi.refresh(new RefreshTokenRequest(refreshToken)).execute();
                if (response.code() == 401) {
                    tokenManager.clearTokens();
                    AuthError err = parseError(response);
                    callbackExecutor.execute(() -> callback.onError(err));
                    return;
                }
                if (!response.isSuccessful() || response.body() == null || response.body().getData() == null) {
                    AuthError err = parseError(response);
                    callbackExecutor.execute(() -> callback.onError(err));
                    return;
                }
                AuthResponseDto tokens = response.body().getData();
                tokenManager.saveTokens(
                        tokens.getAccessToken(), tokens.getRefreshToken(), tokens.getExpiresAt());
                callbackExecutor.execute(() -> callback.onSuccess(tokens));
            } catch (IOException e) {
                // Keep stored refresh token intact when offline (UI_DESIGN P01 / N1).
                callbackExecutor.execute(() -> callback.onError(AuthError.network()));
            }
        });
    }

    public void logout(@NonNull CallbackResult<Void> callback) {
        ioExecutor.execute(() -> {
            String refreshToken = tokenManager.getRefreshToken();
            try {
                if (refreshToken != null && !refreshToken.isEmpty()) {
                    authApi.logoutSession(new RefreshTokenRequest(refreshToken)).execute();
                }
            } catch (IOException ignored) {
                // Best-effort server revocation; local token wipe below is authoritative on device.
            } finally {
                tokenManager.clearTokens();
            }
            callbackExecutor.execute(() -> callback.onSuccess(null));
        });
    }

    public void fetchProfile(@NonNull CallbackResult<UserProfileDto> callback) {
        ioExecutor.execute(() -> {
            try {
                Response<ApiResponse<UserProfileDto>> response = authApi.getProfile().execute();
                if (!response.isSuccessful() || response.body() == null || response.body().getData() == null) {
                    AuthError err = parseError(response);
                    callbackExecutor.execute(() -> callback.onError(err));
                    return;
                }
                UserProfileDto profile = response.body().getData();
                callbackExecutor.execute(() -> callback.onSuccess(profile));
            } catch (IOException e) {
                callbackExecutor.execute(() -> callback.onError(AuthError.network()));
            }
        });
    }

    public void updateProfile(
            @NonNull UpdateProfileRequestDto patch,
            @NonNull CallbackResult<UserProfileDto> callback) {
        ioExecutor.execute(() -> {
            try {
                Response<ApiResponse<UserProfileDto>> response = authApi.updateProfile(patch).execute();
                if (!response.isSuccessful() || response.body() == null || response.body().getData() == null) {
                    AuthError err = parseError(response);
                    callbackExecutor.execute(() -> callback.onError(err));
                    return;
                }
                UserProfileDto updated = response.body().getData();
                callbackExecutor.execute(() -> callback.onSuccess(updated));
            } catch (IOException e) {
                callbackExecutor.execute(() -> callback.onError(AuthError.network()));
            }
        });
    }

    public static final class StampStats {
        private final int unlockedHeritages;
        private final int unlockedLandmarks;
        private final int totalStamps;

        public StampStats(int unlockedHeritages, int unlockedLandmarks, int totalStamps) {
            this.unlockedHeritages = unlockedHeritages;
            this.unlockedLandmarks = unlockedLandmarks;
            this.totalStamps = totalStamps;
        }

        public int getUnlockedHeritages() {
            return unlockedHeritages;
        }

        public int getUnlockedLandmarks() {
            return unlockedLandmarks;
        }

        public int getTotalStamps() {
            return totalStamps;
        }
    }

    public void fetchStampStats(@NonNull CallbackResult<StampStats> callback) {
        ioExecutor.execute(() -> {
            try {
                Response<ApiResponse<JsonArray>> response = authApi.getMyStamps().execute();
                if (!response.isSuccessful() || response.body() == null || response.body().getData() == null) {
                    AuthError err = parseError(response);
                    callbackExecutor.execute(() -> callback.onError(err));
                    return;
                }
                StampStats stats = parseStampStats(response.body().getData());
                callbackExecutor.execute(() -> callback.onSuccess(stats));
            } catch (IOException e) {
                callbackExecutor.execute(() -> callback.onError(AuthError.network()));
            }
        });
    }

    @NonNull
    public static StampStats parseStampStats(@Nullable JsonArray groups) {
        if (groups == null) {
            return new StampStats(0, 0, 0);
        }
        int heritages = 0;
        int landmarks = 0;
        for (JsonElement el : groups) {
            if (el == null || !el.isJsonObject()) continue;
            JsonObject group = el.getAsJsonObject();
            if (group.has("heritageStamp") && group.get("heritageStamp").isJsonObject()) {
                JsonObject hs = group.getAsJsonObject("heritageStamp");
                if (hs.has("collected") && hs.get("collected").getAsBoolean()) {
                    heritages++;
                }
            }
            if (group.has("landmarkStamps") && group.get("landmarkStamps").isJsonArray()) {
                for (JsonElement lEl : group.getAsJsonArray("landmarkStamps")) {
                    if (lEl != null && lEl.isJsonObject()) {
                        JsonObject ls = lEl.getAsJsonObject();
                        if (ls.has("collected") && ls.get("collected").getAsBoolean()) {
                            landmarks++;
                        }
                    }
                }
            }
        }
        return new StampStats(heritages, landmarks, heritages + landmarks);
    }

    public static final class StampEntry {
        public final String id;
        @Nullable public final String landmarkId;
        public final boolean collected;
        @Nullable public final String artworkUrl;

        public StampEntry(String id, @Nullable String landmarkId, boolean collected, @Nullable String artworkUrl) {
            this.id = id;
            this.landmarkId = landmarkId;
            this.collected = collected;
            this.artworkUrl = artworkUrl;
        }
    }

    public static final class StampGroup {
        public final String destinationId;
        public final String destinationName;
        @Nullable public final StampEntry heritageStamp;
        public final java.util.List<StampEntry> landmarkStamps;

        public StampGroup(String destinationId, String destinationName, @Nullable StampEntry heritageStamp,
                          java.util.List<StampEntry> landmarkStamps) {
            this.destinationId = destinationId;
            this.destinationName = destinationName;
            this.heritageStamp = heritageStamp;
            this.landmarkStamps = landmarkStamps;
        }

        public int collectedCount() {
            int count = (heritageStamp != null && heritageStamp.collected) ? 1 : 0;
            for (StampEntry e : landmarkStamps) {
                if (e.collected) count++;
            }
            return count;
        }

        public int totalCount() {
            return (heritageStamp != null ? 1 : 0) + landmarkStamps.size();
        }
    }

    public void fetchStampCollection(@NonNull CallbackResult<java.util.List<StampGroup>> callback) {
        ioExecutor.execute(() -> {
            try {
                Response<ApiResponse<JsonArray>> response = authApi.getMyStamps().execute();
                if (!response.isSuccessful() || response.body() == null || response.body().getData() == null) {
                    AuthError err = parseError(response);
                    callbackExecutor.execute(() -> callback.onError(err));
                    return;
                }
                java.util.List<StampGroup> groups = parseStampCollection(response.body().getData());
                callbackExecutor.execute(() -> callback.onSuccess(groups));
            } catch (IOException e) {
                callbackExecutor.execute(() -> callback.onError(AuthError.network()));
            }
        });
    }

    @NonNull
    public static java.util.List<StampGroup> parseStampCollection(@Nullable JsonArray groups) {
        java.util.List<StampGroup> out = new java.util.ArrayList<>();
        if (groups == null) {
            return out;
        }
        for (JsonElement el : groups) {
            if (el == null || !el.isJsonObject()) continue;
            JsonObject g = el.getAsJsonObject();
            String destId = "";
            String destName = "";
            if (g.has("destination") && g.get("destination").isJsonObject()) {
                JsonObject d = g.getAsJsonObject("destination");
                destId = d.has("id") && !d.get("id").isJsonNull() ? d.get("id").getAsString() : "";
                destName = d.has("name") && !d.get("name").isJsonNull() ? d.get("name").getAsString() : "";
            }
            StampEntry heritage = null;
            if (g.has("heritageStamp") && g.get("heritageStamp").isJsonObject()) {
                heritage = parseStampEntry(g.getAsJsonObject("heritageStamp"));
            }
            java.util.List<StampEntry> lms = new java.util.ArrayList<>();
            if (g.has("landmarkStamps") && g.get("landmarkStamps").isJsonArray()) {
                for (JsonElement lEl : g.getAsJsonArray("landmarkStamps")) {
                    if (lEl != null && lEl.isJsonObject()) {
                        lms.add(parseStampEntry(lEl.getAsJsonObject()));
                    }
                }
            }
            out.add(new StampGroup(destId, destName, heritage, lms));
        }
        return out;
    }

    private static StampEntry parseStampEntry(@NonNull JsonObject obj) {
        String id = obj.has("id") && !obj.get("id").isJsonNull() ? obj.get("id").getAsString() : "";
        String landmarkId = obj.has("landmarkId") && !obj.get("landmarkId").isJsonNull()
                ? obj.get("landmarkId").getAsString() : null;
        boolean collected = obj.has("collected") && !obj.get("collected").isJsonNull()
                && obj.get("collected").getAsBoolean();
        String artworkUrl = obj.has("artworkUrl") && !obj.get("artworkUrl").isJsonNull()
                ? obj.get("artworkUrl").getAsString() : null;
        return new StampEntry(id, landmarkId, collected, artworkUrl);
    }

    @NonNull
    private AuthError parseError(@NonNull Response<?> response) {
        int status = response.code();
        int retryAfter = parseRetryAfterSeconds(response.headers().get("Retry-After"));
        String headerRequestId = response.headers().get("X-Request-Id");

        String code = "HTTP_" + status;
        String message = null;
        String requestId = headerRequestId;
        Map<String, String> fields = new LinkedHashMap<>();

        ResponseBody errorBody = response.errorBody();
        if (errorBody != null) {
            try {
                String raw = errorBody.string();
                if (raw != null && !raw.isEmpty()) {
                    ApiErrorResponse parsed = gson.fromJson(raw, ApiErrorResponse.class);
                    if (parsed != null) {
                        if (parsed.getCode() != null && !parsed.getCode().isEmpty()) {
                            code = parsed.getCode();
                        }
                        message = parsed.getMessage();
                        if (parsed.getRequestId() != null && !parsed.getRequestId().isEmpty()) {
                            requestId = parsed.getRequestId();
                        }
                        for (ApiErrorResponse.FieldDetail detail : parsed.getDetails()) {
                            if (detail != null
                                    && detail.getField() != null
                                    && !detail.getField().isEmpty()
                                    && !fields.containsKey(detail.getField())) {
                                fields.put(detail.getField(),
                                        detail.getReason() == null ? "" : detail.getReason());
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                // Fall back to HTTP status metadata without exposing or logging body contents.
            }
        }
        return new AuthError(status, code, message, requestId, retryAfter, fields);
    }

    private static int parseRetryAfterSeconds(@Nullable String headerValue) {
        if (headerValue == null || headerValue.trim().isEmpty()) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(headerValue.trim()));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }
}
