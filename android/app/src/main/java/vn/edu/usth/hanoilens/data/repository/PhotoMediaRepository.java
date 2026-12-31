package vn.edu.usth.hanoilens.data.repository;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.ResponseBody;
import retrofit2.Response;
import vn.edu.usth.hanoilens.data.api.ApiClient;
import vn.edu.usth.hanoilens.data.api.MediaApi;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.PhotoDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.EditPresetsDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.ExportStatusDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.PhotoEditRequest;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.PhotoExportRequest;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.StickerEntryDto;
import vn.edu.usth.hanoilens.data.model.PhotoVariantDto;

/**
 * Repository powering P34 Photo Viewer, P35 Photo Editor, and P39 Journey Stamp Export (Task T56).
 *
 * <p>Security invariants (SECURITY.md §5 &amp; §6):
 * <ul>
 *   <li>Presigned download/variant URLs are NEVER logged.</li>
 *   <li>Binary downloads use a dedicated {@link OkHttpClient} with NO {@code Authorization} header
 *       and NO {@code HttpLoggingInterceptor}.</li>
 *   <li>Async edit/export polls use bounded exponential backoff {@code 1s -> 2s -> 4s -> 8s} and
 *       stop immediately when the returned {@link Future} is cancelled.</li>
 * </ul>
 */
public class PhotoMediaRepository {

    public static final long[] DEFAULT_BACKOFF_MS = {1000L, 2000L, 4000L, 8000L};
    public static final int DEFAULT_MAX_POLL_ATTEMPTS = 12;

    public static final String CODE_STICKER_NOT_AVAILABLE = "STICKER_NOT_AVAILABLE";
    public static final String CODE_VALIDATION_ERROR = "VALIDATION_ERROR";
    public static final String CODE_PRECISION_ESCALATION = "PRECISION_ESCALATION";
    public static final String CODE_NETWORK_ERROR = "NETWORK_ERROR";
    public static final String CODE_POLL_TIMEOUT = "POLL_TIMEOUT";
    public static final String CODE_PROCESSING_FAILED = "PROCESSING_FAILED";
    public static final String CODE_NOT_FOUND = "NOT_FOUND";
    public static final String CODE_RATE_LIMITED = "RATE_LIMITED";

    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    public static final class ApiError {
        public final int httpCode;
        public final String code;
        public final String message;
        public final String requestId;
        public final int retryAfterSeconds;
        public final boolean networkError;

        public ApiError(
                int httpCode,
                @NonNull String code,
                @Nullable String message,
                @Nullable String requestId,
                int retryAfterSeconds,
                boolean networkError) {
            this.httpCode = httpCode;
            this.code = code;
            this.message = message;
            this.requestId = requestId;
            this.retryAfterSeconds = retryAfterSeconds;
            this.networkError = networkError;
        }

        public static ApiError network() {
            return new ApiError(0, CODE_NETWORK_ERROR, null, null, 0, true);
        }

        public static ApiError timeout() {
            return new ApiError(0, CODE_POLL_TIMEOUT, null, null, 0, false);
        }

        public static ApiError processingFailed(@Nullable String message) {
            return new ApiError(0, CODE_PROCESSING_FAILED, message, null, 0, false);
        }
    }

    public interface ResultCallback<T> {
        void onSuccess(@NonNull T data);

        void onError(@NonNull ApiError error);
    }

    public interface AsyncPollCallback<T> {
        void onSubmitted(@NonNull String jobId);

        void onReady(@NonNull T result);

        void onError(@NonNull ApiError error);
    }

    private static final Gson GSON = new Gson();
    private static volatile OkHttpClient sharedUnloggedDownloadClient;

    private final MediaApi mediaApi;
    private final OkHttpClient unloggedDownloadClient;
    private final ExecutorService executor;
    private final boolean ownsExecutor;
    private final Sleeper sleeper;
    private final long[] backoffMs;
    private final int maxPollAttempts;

    public PhotoMediaRepository(@NonNull Context context) {
        Context app = context.getApplicationContext();
        this.mediaApi = ApiClient.getClient(app).create(MediaApi.class);
        this.unloggedDownloadClient = getSharedUnloggedDownloadClient();
        this.executor = Executors.newCachedThreadPool();
        this.ownsExecutor = true;
        this.sleeper = Thread::sleep;
        this.backoffMs = DEFAULT_BACKOFF_MS;
        this.maxPollAttempts = DEFAULT_MAX_POLL_ATTEMPTS;
    }

    /** Constructor for deterministic JVM unit tests. */
    public PhotoMediaRepository(
            @NonNull MediaApi mediaApi,
            @NonNull OkHttpClient unloggedDownloadClient,
            @NonNull ExecutorService executor,
            @NonNull Sleeper sleeper,
            @NonNull long[] backoffMs,
            int maxPollAttempts) {
        this.mediaApi = mediaApi;
        this.unloggedDownloadClient = unloggedDownloadClient;
        this.executor = executor;
        this.ownsExecutor = false;
        this.sleeper = sleeper;
        this.backoffMs = backoffMs;
        this.maxPollAttempts = maxPollAttempts;
    }

    @NonNull
    public static OkHttpClient getSharedUnloggedDownloadClient() {
        OkHttpClient client = sharedUnloggedDownloadClient;
        if (client == null) {
            synchronized (PhotoMediaRepository.class) {
                client = sharedUnloggedDownloadClient;
                if (client == null) {
                    client = buildUnloggedDownloadClient();
                    sharedUnloggedDownloadClient = client;
                }
            }
        }
        return client;
    }

    @NonNull
    public static OkHttpClient buildUnloggedDownloadClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build();
    }

    /** Runs local disk/EXIF/bitmap work on the repository's background executor. */
    @NonNull
    public Future<?> submitBackground(@NonNull Runnable task) {
        return executor.submit(task);
    }

    /** Releases the repository-owned thread pool when its hosting ViewModel is cleared. */
    public void shutdown() {
        if (ownsExecutor) {
            executor.shutdownNow();
        }
    }

    @NonNull
    public Future<?> getPhoto(@NonNull String photoId, @NonNull ResultCallback<PhotoDto> callback) {
        return executor.submit(() -> getPhotoSync(photoId, callback));
    }

    public void getPhotoSync(@NonNull String photoId, @NonNull ResultCallback<PhotoDto> callback) {
        try {
            Response<ApiResponse<JsonObject>> response = mediaApi.getPhoto(photoId).execute();
            if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                PhotoDto dto = PhotoDto.fromJson(response.body().getData());
                if (dto != null) {
                    callback.onSuccess(dto);
                    return;
                }
            }
            callback.onError(parseHttpError(response));
        } catch (IOException ex) {
            callback.onError(ApiError.network());
        }
    }

    @NonNull
    public Future<?> getVisitPhotos(
            @NonNull String visitId,
            @Nullable String cursor,
            @Nullable Integer limit,
            @NonNull ResultCallback<List<PhotoDto>> callback) {
        return executor.submit(() -> getVisitPhotosSync(visitId, cursor, limit, callback));
    }

    public void getVisitPhotosSync(
            @NonNull String visitId,
            @Nullable String cursor,
            @Nullable Integer limit,
            @NonNull ResultCallback<List<PhotoDto>> callback) {
        try {
            Response<ApiResponse<List<JsonObject>>> response =
                    mediaApi.getVisitPhotos(visitId, cursor, limit).execute();
            if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                List<PhotoDto> photos = new ArrayList<>();
                for (JsonObject obj : response.body().getData()) {
                    PhotoDto dto = PhotoDto.fromJson(obj);
                    if (dto != null && dto.getId() != null) {
                        photos.add(dto);
                    }
                }
                callback.onSuccess(photos);
                return;
            }
            callback.onError(parseHttpError(response));
        } catch (IOException ex) {
            callback.onError(ApiError.network());
        }
    }

    @NonNull
    public Future<?> deletePhoto(@NonNull String photoId, @NonNull ResultCallback<Boolean> callback) {
        return executor.submit(() -> deletePhotoSync(photoId, callback));
    }

    public void deletePhotoSync(@NonNull String photoId, @NonNull ResultCallback<Boolean> callback) {
        try {
            Response<Void> response = mediaApi.deletePhoto(photoId).execute();
            if (response.isSuccessful()) {
                callback.onSuccess(Boolean.TRUE);
                return;
            }
            callback.onError(parseHttpError(response));
        } catch (IOException ex) {
            callback.onError(ApiError.network());
        }
    }

    @NonNull
    public Future<?> patchPhotoLocationPrecision(
            @NonNull String photoId,
            @NonNull String locationPrecision,
            @NonNull ResultCallback<PhotoDto> callback) {
        return executor.submit(() -> {
            try {
                JsonObject body = new JsonObject();
                body.addProperty("locationPrecision", locationPrecision);
                Response<ApiResponse<JsonObject>> response = mediaApi.patchPhoto(photoId, body).execute();
                if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                    PhotoDto dto = PhotoDto.fromJson(response.body().getData());
                    if (dto != null) {
                        callback.onSuccess(dto);
                        return;
                    }
                }
                callback.onError(parseHttpError(response));
            } catch (IOException ex) {
                callback.onError(ApiError.network());
            }
        });
    }

    @NonNull
    public Future<?> getStickers(@NonNull ResultCallback<List<StickerEntryDto>> callback) {
        return executor.submit(() -> getStickersSync(callback));
    }

    public void getStickersSync(@NonNull ResultCallback<List<StickerEntryDto>> callback) {
        try {
            Response<ApiResponse<List<JsonObject>>> response = mediaApi.getStickers().execute();
            if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                List<StickerEntryDto> list = new ArrayList<>();
                for (JsonObject obj : response.body().getData()) {
                    StickerEntryDto entry = StickerEntryDto.fromJson(obj);
                    if (entry != null) {
                        list.add(entry);
                    }
                }
                callback.onSuccess(list);
                return;
            }
            callback.onError(parseHttpError(response));
        } catch (IOException ex) {
            callback.onError(ApiError.network());
        }
    }

    @NonNull
    public Future<?> getEditPresets(@NonNull ResultCallback<EditPresetsDto> callback) {
        return executor.submit(() -> getEditPresetsSync(callback));
    }

    public void getEditPresetsSync(@NonNull ResultCallback<EditPresetsDto> callback) {
        try {
            Response<ApiResponse<JsonObject>> response = mediaApi.getEditPresets().execute();
            if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                callback.onSuccess(EditPresetsDto.fromJson(response.body().getData()));
                return;
            }
            callback.onError(parseHttpError(response));
        } catch (IOException ex) {
            callback.onError(ApiError.network());
        }
    }

    @NonNull
    public Future<?> submitEditAndPoll(
            @NonNull String photoId,
            @NonNull PhotoEditRequest request,
            @Nullable String idempotencyKey,
            @NonNull AsyncPollCallback<PhotoDto> callback) {
        String key = (idempotencyKey != null && !idempotencyKey.trim().isEmpty())
                ? idempotencyKey.trim() : UUID.randomUUID().toString();
        return executor.submit(() -> submitEditAndPollSync(photoId, request, key, callback));
    }

    public void submitEditAndPollSync(
            @NonNull String photoId,
            @NonNull PhotoEditRequest request,
            @NonNull String idempotencyKey,
            @NonNull AsyncPollCallback<PhotoDto> callback) {
        try {
            Response<ApiResponse<JsonObject>> createResp =
                    mediaApi.createPhotoEdit(photoId, request, idempotencyKey).execute();
            if (!createResp.isSuccessful()
                    || createResp.body() == null
                    || createResp.body().getData() == null) {
                callback.onError(parseHttpError(createResp));
                return;
            }
            JsonObject data = createResp.body().getData();
            String variantId = extractString(data, "id");
            if (variantId == null || variantId.trim().isEmpty()) {
                callback.onError(ApiError.processingFailed("Missing variant id"));
                return;
            }
            callback.onSubmitted(variantId);

            // Poll GET /v1/photos/{photoId} using 1 -> 2 -> 4 -> 8s backoff until EDIT variant READY/FAILED
            for (int attempt = 0; attempt < maxPollAttempts; attempt++) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                if (attempt > 0) {
                    long delay = backoffDelay(attempt - 1);
                    try {
                        sleeper.sleep(delay);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                Response<ApiResponse<JsonObject>> pollResp = mediaApi.getPhoto(photoId).execute();
                if (!pollResp.isSuccessful()) {
                    int code = pollResp.code();
                    if (code == 401 || code == 403 || code == 404) {
                        callback.onError(parseHttpError(pollResp));
                        return;
                    }
                    continue;
                }
                if (pollResp.body() == null || pollResp.body().getData() == null) {
                    continue;
                }
                PhotoDto photo = PhotoDto.fromJson(pollResp.body().getData());
                if (photo == null) {
                    continue;
                }
                PhotoVariantDto variant = photo.findVariantById(variantId);
                if (variant != null) {
                    if (PhotoDto.STATUS_READY.equalsIgnoreCase(variant.getStatus())) {
                        callback.onReady(photo);
                        return;
                    }
                    if (PhotoDto.STATUS_FAILED.equalsIgnoreCase(variant.getStatus())) {
                        callback.onError(ApiError.processingFailed("Edit processing failed"));
                        return;
                    }
                }
            }
            callback.onError(ApiError.timeout());
        } catch (IOException ex) {
            callback.onError(ApiError.network());
        }
    }

    @NonNull
    public Future<?> submitExportAndPoll(
            @NonNull String photoId,
            @NonNull PhotoExportRequest request,
            @Nullable String idempotencyKey,
            @NonNull AsyncPollCallback<ExportStatusDto> callback) {
        String key = (idempotencyKey != null && !idempotencyKey.trim().isEmpty())
                ? idempotencyKey.trim() : UUID.randomUUID().toString();
        return executor.submit(() -> submitExportAndPollSync(photoId, request, key, callback));
    }

    public void submitExportAndPollSync(
            @NonNull String photoId,
            @NonNull PhotoExportRequest request,
            @NonNull String idempotencyKey,
            @NonNull AsyncPollCallback<ExportStatusDto> callback) {
        try {
            Response<ApiResponse<JsonObject>> createResp =
                    mediaApi.createPhotoExport(photoId, request, idempotencyKey).execute();
            if (!createResp.isSuccessful()
                    || createResp.body() == null
                    || createResp.body().getData() == null) {
                callback.onError(parseHttpError(createResp));
                return;
            }
            ExportStatusDto created = ExportStatusDto.fromJson(createResp.body().getData());
            if (created == null) {
                callback.onError(ApiError.processingFailed("Invalid export response"));
                return;
            }
            callback.onSubmitted(created.getId());
            if (ExportStatusDto.STATUS_READY.equalsIgnoreCase(created.getStatus())
                    && created.getDownloadUrl() != null) {
                callback.onReady(created);
                return;
            }

            // Poll GET /v1/exports/{exportId} using 1 -> 2 -> 4 -> 8s backoff
            for (int attempt = 0; attempt < maxPollAttempts; attempt++) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                long delay = backoffDelay(attempt);
                try {
                    sleeper.sleep(delay);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
                Response<ApiResponse<JsonObject>> pollResp = mediaApi.getExport(created.getId()).execute();
                if (!pollResp.isSuccessful()) {
                    int code = pollResp.code();
                    if (code == 401 || code == 403 || code == 404) {
                        callback.onError(parseHttpError(pollResp));
                        return;
                    }
                    continue;
                }
                if (pollResp.body() == null || pollResp.body().getData() == null) {
                    continue;
                }
                ExportStatusDto polled = ExportStatusDto.fromJson(pollResp.body().getData());
                if (polled == null) {
                    continue;
                }
                if (ExportStatusDto.STATUS_READY.equalsIgnoreCase(polled.getStatus())
                        && polled.getDownloadUrl() != null) {
                    callback.onReady(polled);
                    return;
                }
                if (ExportStatusDto.STATUS_FAILED.equalsIgnoreCase(polled.getStatus())) {
                    callback.onError(ApiError.processingFailed("Export rendering failed"));
                    return;
                }
            }
            callback.onError(ApiError.timeout());
        } catch (IOException ex) {
            callback.onError(ApiError.network());
        }
    }

    /**
     * Downloads raw JPEG bytes from a short-lived presigned GET URL using an unauthenticated,
     * non-logging {@link OkHttpClient}. Never logs the URL.
     */
    @NonNull
    public byte[] downloadBinarySync(@NonNull String signedUrl) throws IOException {
        Request req = new Request.Builder().url(signedUrl).get().build();
        try (okhttp3.Response response = unloggedDownloadClient.newCall(req).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Download failed with HTTP " + response.code());
            }
            ResponseBody body = response.body();
            if (body == null) {
                throw new IOException("Empty binary response");
            }
            return body.bytes();
        }
    }

    @NonNull
    public Future<?> downloadBinary(
            @NonNull String signedUrl, @NonNull ResultCallback<byte[]> callback) {
        return executor.submit(() -> {
            try {
                byte[] bytes = downloadBinarySync(signedUrl);
                callback.onSuccess(bytes);
            } catch (IOException ex) {
                callback.onError(ApiError.network());
            }
        });
    }

    private long backoffDelay(int index) {
        if (backoffMs.length == 0) {
            return 1000L;
        }
        return backoffMs[Math.min(Math.max(0, index), backoffMs.length - 1)];
    }

    @NonNull
    private static ApiError parseHttpError(@NonNull Response<?> response) {
        int httpCode = response.code();
        String code = httpCode == 404 ? CODE_NOT_FOUND
                : (httpCode == 429 ? CODE_RATE_LIMITED : "HTTP_" + httpCode);
        String message = null;
        String requestId = response.headers().get("X-Request-Id");
        int retryAfter = parseRetryAfter(response.headers().get("Retry-After"));

        try (ResponseBody errBody = response.errorBody()) {
            if (errBody != null) {
                String raw = errBody.string();
                JsonObject root = GSON.fromJson(raw, JsonObject.class);
                if (root != null && root.has("error") && root.get("error").isJsonObject()) {
                    JsonObject err = root.getAsJsonObject("error");
                    String parsedCode = extractString(err, "code");
                    if (parsedCode != null && !parsedCode.trim().isEmpty()) {
                        code = parsedCode.trim();
                    }
                    message = extractString(err, "message");
                    String parsedReqId = extractString(err, "requestId");
                    if (parsedReqId != null && !parsedReqId.trim().isEmpty()) {
                        requestId = parsedReqId.trim();
                    }
                }
            }
        } catch (Exception ignored) {
            // Fall back to HTTP status code when body is absent or non-JSON.
        }
        return new ApiError(httpCode, code, message, requestId, retryAfter, false);
    }

    private static int parseRetryAfter(@Nullable String value) {
        if (value == null || value.trim().isEmpty()) {
            return 0;
        }
        try {
            return Math.max(1, Integer.parseInt(value.trim()));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    @Nullable
    private static String extractString(@NonNull JsonObject obj, @NonNull String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return null;
        }
        JsonElement el = obj.get(key);
        try {
            return el.getAsString();
        } catch (Exception ignored) {
            return null;
        }
    }
}
