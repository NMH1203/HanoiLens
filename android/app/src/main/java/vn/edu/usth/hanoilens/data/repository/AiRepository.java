package vn.edu.usth.hanoilens.data.repository;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Response;
import vn.edu.usth.hanoilens.data.api.AiApi;
import vn.edu.usth.hanoilens.data.api.ApiClient;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.LandmarkDetailDto;
import vn.edu.usth.hanoilens.data.model.QaAnswerDto;
import vn.edu.usth.hanoilens.data.model.QaRequestDto;
import vn.edu.usth.hanoilens.data.model.RecognitionResultDto;
import vn.edu.usth.hanoilens.data.model.RecognitionUnlockResultDto;
import vn.edu.usth.hanoilens.data.model.RecognizeAndUnlockHeritageRequestDto;
import vn.edu.usth.hanoilens.data.model.RecognizeLandmarkRequestDto;
import vn.edu.usth.hanoilens.data.model.UnlockLandmarkRequestDto;
import vn.edu.usth.hanoilens.data.model.UnlockLandmarkResponseDto;

/**
 * Repository for landmark image recognition, landmark unlocking, cultural detail retrieval, and
 * historical RAG Q&amp;A (T37).
 *
 * <p>Privacy rule: never reads or transmits device coordinates.
 */
public class AiRepository {

    public interface CallbackResult<T> {
        void onSuccess(@NonNull T data);

        void onError(@NonNull AiError error);
    }

    public static final class AiError {
        private final int httpStatus;
        private final String code;
        private final String message;
        private final String requestId;
        private final int retryAfterSeconds;

        public AiError(
                int httpStatus,
                @NonNull String code,
                @Nullable String message,
                @Nullable String requestId,
                int retryAfterSeconds) {
            this.httpStatus = httpStatus;
            this.code = code;
            this.message = message;
            this.requestId = requestId;
            this.retryAfterSeconds = Math.max(0, retryAfterSeconds);
        }

        public static AiError network() {
            return new AiError(0, "NETWORK", null, null, 0);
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

        public boolean isOffline() {
            return httpStatus == 0 || "NETWORK".equals(code);
        }

        public boolean isAiUnavailable() {
            return httpStatus == 503;
        }

        public boolean isRateLimited() {
            return httpStatus == 429;
        }
    }

    private final AiApi aiApi;
    private final Executor ioExecutor;
    private final Executor callbackExecutor;

    public AiRepository(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        this.aiApi = ApiClient.getClient(appContext).create(AiApi.class);
        this.ioExecutor = Executors.newCachedThreadPool();
        this.callbackExecutor = ContextCompat.getMainExecutor(appContext);
    }

    public AiRepository(
            @NonNull AiApi aiApi,
            @NonNull Executor ioExecutor,
            @NonNull Executor callbackExecutor) {
        this.aiApi = aiApi;
        this.ioExecutor = ioExecutor;
        this.callbackExecutor = callbackExecutor;
    }

    public AiRepository(@NonNull AiApi aiApi) {
        this(aiApi, Runnable::run, Runnable::run);
    }

    public void recognizeLandmark(
            @NonNull String photoId, @NonNull CallbackResult<RecognitionResultDto> callback) {
        executeCall(aiApi.recognizeLandmark(new RecognizeLandmarkRequestDto(photoId)), callback);
    }

    public void recognizeAndUnlockHeritage(
            @NonNull String imageBase64,
            @Nullable Double latitude,
            @Nullable Double longitude,
            @Nullable String locationPrecision,
            @NonNull CallbackResult<RecognitionUnlockResultDto> callback) {
        executeCall(
                aiApi.recognizeAndUnlockHeritage(
                        new RecognizeAndUnlockHeritageRequestDto(
                                imageBase64, latitude, longitude, locationPrecision)),
                callback);
    }

    public void unlockVisitLandmark(
            @NonNull String visitId,
            @NonNull String landmarkId,
            @NonNull String recognitionId,
            @NonNull CallbackResult<UnlockLandmarkResponseDto> callback) {
        executeCall(
                aiApi.unlockVisitLandmark(
                        visitId, landmarkId, new UnlockLandmarkRequestDto(recognitionId)),
                callback);
    }

    public void getLandmarkDetail(
            @NonNull String landmarkId, @NonNull CallbackResult<LandmarkDetailDto> callback) {
        executeCall(aiApi.getLandmarkDetail(landmarkId), callback);
    }

    public void askQuestion(
            @NonNull String destinationId,
            @Nullable String landmarkId,
            @NonNull String question,
            @Nullable String locale,
            @NonNull CallbackResult<QaAnswerDto> callback) {
        executeCall(
                aiApi.askHistoricalQuestion(
                        new QaRequestDto(destinationId, landmarkId, question.trim(), locale)),
                callback);
    }

    private <T> void executeCall(
            @NonNull Call<ApiResponse<T>> call, @NonNull CallbackResult<T> callback) {
        ioExecutor.execute(() -> {
            try {
                Response<ApiResponse<T>> response = call.execute();
                if (!response.isSuccessful()
                        || response.body() == null
                        || response.body().getData() == null) {
                    AiError err = parseError(response);
                    callbackExecutor.execute(() -> callback.onError(err));
                    return;
                }
                T payload = response.body().getData();
                callbackExecutor.execute(() -> callback.onSuccess(payload));
            } catch (IOException e) {
                callbackExecutor.execute(() -> callback.onError(AiError.network()));
            }
        });
    }

    @NonNull
    public static String confidenceTierKey(double confidence) {
        if (confidence >= 0.85) {
            return "HIGH";
        }
        if (confidence >= 0.65) {
            return "MEDIUM";
        }
        return "LOW";
    }

    @NonNull
    private static AiError parseError(@NonNull Response<?> response) {
        int status = response.code();
        int retryAfter = parseRetryAfterSeconds(response.headers().get("Retry-After"));
        String code = "HTTP_" + status;
        String message = null;
        String requestId = response.headers().get("X-Request-Id");

        ResponseBody body = response.errorBody();
        if (body != null) {
            try {
                String raw = body.string();
                if (raw != null && !raw.isEmpty()) {
                    JsonElement rootEl = JsonParser.parseString(raw);
                    if (rootEl.isJsonObject()) {
                        JsonObject errObj = rootEl.getAsJsonObject().getAsJsonObject("error");
                        if (errObj != null) {
                            if (errObj.has("code") && !errObj.get("code").isJsonNull()) {
                                code = errObj.get("code").getAsString();
                            }
                            if (errObj.has("message") && !errObj.get("message").isJsonNull()) {
                                message = errObj.get("message").getAsString();
                            }
                            if (errObj.has("requestId") && !errObj.get("requestId").isJsonNull()) {
                                requestId = errObj.get("requestId").getAsString();
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return new AiError(status, code, message, requestId, retryAfter);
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
