package vn.edu.usth.hanoilens.data.repository;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import vn.edu.usth.hanoilens.data.api.ApiClient;
import vn.edu.usth.hanoilens.data.api.MediaApi;
import vn.edu.usth.hanoilens.data.local.AppDatabase;
import vn.edu.usth.hanoilens.data.local.PendingUploadDao;
import vn.edu.usth.hanoilens.data.local.PendingUploadEntity;
import vn.edu.usth.hanoilens.data.model.ApiResponse;

/**
 * Room-backed offline photo upload queue manager (UI_DESIGN §7.3 N3 / §7.5 B7, B8, B10 / T55).
 *
 * <p>Security &amp; Privacy Guarantees:
 * <ul>
 *   <li>Zero GPS coordinates are ever accepted, stored, or transmitted.</li>
 *   <li>Presigned S3 {@code uploadUrl}s are used via an unlogged {@link OkHttpClient} and never written to logs.</li>
 * </ul>
 */
public class OfflineUploadQueueManager {

    public static final long MAX_PHOTO_BYTES = 25L * 1024L * 1024L; // 25 MB (26,214,400 bytes)
    public static final String ERROR_TOO_LARGE = "TOO_LARGE";
    public static final String ERROR_UNSUPPORTED_MEDIA_TYPE = "UNSUPPORTED_MEDIA_TYPE";
    public static final String ERROR_FILE_MISSING = "FILE_MISSING";
    public static final String ERROR_UPLOAD_REJECTED = "UPLOAD_REJECTED";
    public static final String ERROR_INVALID_PHOTO_RESPONSE = "INVALID_PHOTO_RESPONSE";
    public static final String ERROR_PROCESSING_FAILED = "PROCESSING_FAILED";

    private static volatile OfflineUploadQueueManager instance;

    private final PendingUploadDao dao;
    private final MediaApi mediaApi;
    private final OkHttpClient presignedPutClient;
    private final Executor workerExecutor;
    private volatile boolean networkCallbackRegistered = false;

    public OfflineUploadQueueManager(
            @NonNull PendingUploadDao dao,
            @NonNull MediaApi mediaApi,
            @NonNull OkHttpClient presignedPutClient,
            @NonNull Executor workerExecutor) {
        this.dao = dao;
        this.mediaApi = mediaApi;
        this.presignedPutClient = presignedPutClient;
        this.workerExecutor = workerExecutor;
    }

    public static OfflineUploadQueueManager getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (OfflineUploadQueueManager.class) {
                if (instance == null) {
                    Context app = context.getApplicationContext();
                    PendingUploadDao dao = AppDatabase.getDatabase(app).pendingUploadDao();
                    MediaApi mediaApi = ApiClient.getClient(app).create(MediaApi.class);
                    // Dedicated client with ZERO logging interceptors so presigned URLs are never logged.
                    OkHttpClient putClient = new OkHttpClient.Builder().build();
                    instance = new OfflineUploadQueueManager(
                            dao, mediaApi, putClient, Executors.newSingleThreadExecutor());
                }
            }
        }
        return instance;
    }

    /** Registers a system connectivity listener that drains queued uploads whenever network returns. */
    public synchronized void registerNetworkCallback(@NonNull Context context) {
        if (networkCallbackRegistered) {
            return;
        }
        ConnectivityManager cm = (ConnectivityManager) context.getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return;
        }
        try {
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            cm.registerNetworkCallback(request, new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    drainQueueAsync();
                }
            });
            networkCallbackRegistered = true;
        } catch (SecurityException ignored) {
        }
    }

    /**
     * Enqueues a local photo file for upload and schedules background draining.
     * Validates size (&lt;= 25 MB, B7) and MIME type (JPEG/PNG, B8) immediately.
     */
    @NonNull
    public PendingUploadEntity enqueuePhoto(
            @NonNull File photoFile,
            @NonNull String visitId,
            @Nullable String destinationId,
            @NonNull String mimeType,
            @Nullable String capturedAtIso,
            @Nullable String locationPrecision) {
        long now = System.currentTimeMillis();
        String localId = UUID.randomUUID().toString();
        String safePrecision = (locationPrecision == null || locationPrecision.trim().isEmpty())
                ? "DESTINATION" : locationPrecision.trim();
        String safeCapturedAt = (capturedAtIso == null || capturedAtIso.trim().isEmpty())
                ? Instant.ofEpochMilli(now).toString() : capturedAtIso.trim();

        if (!isSupportedMimeType(mimeType)) {
            PendingUploadEntity rejected = new PendingUploadEntity(
                    localId, photoFile.getAbsolutePath(), photoFile.getName(), visitId, destinationId,
                    mimeType, Math.max(0L, photoFile.length()), "", safeCapturedAt, safePrecision,
                    "upload-" + localId, null, null, PendingUploadEntity.STATUS_FAILED,
                    ERROR_UNSUPPORTED_MEDIA_TYPE, 0, now, now);
            workerExecutor.execute(() -> dao.upsert(rejected));
            return rejected;
        }

        if (!photoFile.exists() || !photoFile.isFile()) {
            PendingUploadEntity missing = new PendingUploadEntity(
                    localId, photoFile.getAbsolutePath(), photoFile.getName(), visitId, destinationId,
                    mimeType, 0L, "", safeCapturedAt, safePrecision,
                    "upload-" + localId, null, null, PendingUploadEntity.STATUS_FAILED,
                    ERROR_FILE_MISSING, 0, now, now);
            workerExecutor.execute(() -> dao.upsert(missing));
            return missing;
        }

        long size = photoFile.length();
        if (size <= 0L || size > MAX_PHOTO_BYTES) {
            PendingUploadEntity tooLarge = new PendingUploadEntity(
                    localId, photoFile.getAbsolutePath(), photoFile.getName(), visitId, destinationId,
                    mimeType, size, "", safeCapturedAt, safePrecision,
                    "upload-" + localId, null, null, PendingUploadEntity.STATUS_FAILED,
                    ERROR_TOO_LARGE, 0, now, now);
            workerExecutor.execute(() -> dao.upsert(tooLarge));
            return tooLarge;
        }

        String sha256Base64 = computeSha256Base64(photoFile);
        PendingUploadEntity queued = new PendingUploadEntity(
                localId, photoFile.getAbsolutePath(), photoFile.getName(), visitId, destinationId,
                mimeType, size, sha256Base64, safeCapturedAt, safePrecision,
                "upload-" + localId, null, null, PendingUploadEntity.STATUS_QUEUED,
                null, 0, now, now);

        workerExecutor.execute(() -> {
            dao.upsert(queued);
            drainQueueSync();
        });
        return queued;
    }

    public void drainQueueAsync() {
        workerExecutor.execute(this::drainQueueSync);
    }

    /** Processes queued and interrupted uploads in FIFO order on the single queue worker. */
    public synchronized void drainQueueSync() {
        List<PendingUploadEntity> queuedItems = dao.listResumableFifo();
        for (PendingUploadEntity item : queuedItems) {
            if (!processSingleItem(item, false)) {
                break;
            }
        }
    }

    /**
     * @return {@code true} to keep draining remaining items, or {@code false} to pause draining
     *         (e.g., on {@code 401 Unauthorized} until the user signs in again).
     */
    private boolean processSingleItem(@NonNull PendingUploadEntity item, boolean refreshedExpiredUrl) {
        File file = new File(item.getLocalFilePath());
        if (!file.exists()) {
            markFailed(item, ERROR_FILE_MISSING);
            return true;
        }

        item.setStatus(PendingUploadEntity.STATUS_UPLOADING);
        item.setUpdatedAtMs(System.currentTimeMillis());
        dao.update(item);

        try {
            JsonObject createReq = new JsonObject();
            createReq.addProperty("visitId", item.getVisitId());
            createReq.addProperty("fileName", item.getFileName());
            createReq.addProperty("contentType", item.getMimeType());
            createReq.addProperty("sizeBytes", item.getSizeBytes());
            createReq.addProperty("sha256", item.getSha256Base64());
            createReq.addProperty("capturedAt", item.getCapturedAtIso());
            createReq.addProperty("locationPrecision", item.getLocationPrecision());

            retrofit2.Response<ApiResponse<JsonObject>> sessionResp =
                    mediaApi.createUpload(createReq, item.getIdempotencyKey()).execute();
            if (sessionResp.code() == 401) {
                requeueForLater(item);
                return false;
            }
            if (sessionResp.code() == 413) {
                markFailed(item, ERROR_TOO_LARGE);
                return true;
            }
            if (sessionResp.code() == 415) {
                markFailed(item, ERROR_UNSUPPORTED_MEDIA_TYPE);
                return true;
            }
            if (!sessionResp.isSuccessful()) {
                if (isRetryableHttpCode(sessionResp.code())) {
                    requeueForLater(item);
                } else {
                    markFailed(item, extractApiErrorCode(sessionResp, ERROR_UPLOAD_REJECTED));
                }
                return true;
            }
            if (sessionResp.body() == null || sessionResp.body().getData() == null) {
                markFailed(item, ERROR_UPLOAD_REJECTED);
                return true;
            }

            JsonObject sessionData = sessionResp.body().getData();
            String uploadId = getString(sessionData, "uploadId");
            String uploadUrl = getString(sessionData, "uploadUrl");
            if (uploadId == null || uploadId.trim().isEmpty()
                    || uploadUrl == null || uploadUrl.trim().isEmpty()) {
                markFailed(item, ERROR_UPLOAD_REJECTED);
                return true;
            }
            item.setRemoteUploadId(uploadId);

            RequestBody putBody = RequestBody.create(readAllBytes(file), MediaType.parse(item.getMimeType()));
            Request.Builder putBuilder = new Request.Builder()
                    .url(uploadUrl)
                    .put(putBody);

            if (sessionData.has("requiredHeaders") && sessionData.get("requiredHeaders").isJsonObject()) {
                JsonObject hdrs = sessionData.getAsJsonObject("requiredHeaders");
                for (Map.Entry<String, JsonElement> entry : hdrs.entrySet()) {
                    if (entry.getValue() != null && !entry.getValue().isJsonNull()) {
                        putBuilder.header(entry.getKey(), entry.getValue().getAsString());
                    }
                }
            }

            String etag;
            try (Response putResponse = presignedPutClient.newCall(putBuilder.build()).execute()) {
                if ((putResponse.code() == 403 || putResponse.code() == 400) && !refreshedExpiredUrl) {
                    // UI_DESIGN §7.5 B10: Presigned URL expired -> transparently create a fresh upload session once.
                    item.setIdempotencyKey("upload-" + UUID.randomUUID());
                    item.setRemoteUploadId(null);
                    dao.update(item);
                    return processSingleItem(item, true);
                }
                if (!putResponse.isSuccessful()) {
                    if (isRetryableHttpCode(putResponse.code())) {
                        requeueForLater(item);
                    } else {
                        markFailed(item, ERROR_UPLOAD_REJECTED);
                    }
                    return true;
                }
                etag = putResponse.header("ETag");
            }

            JsonObject completeReq = new JsonObject();
            if (etag != null && !etag.isEmpty()) {
                completeReq.addProperty("etag", etag);
            }
            String completeIdemKey = "complete-" + uploadId;
            retrofit2.Response<ApiResponse<JsonObject>> completeResp =
                    mediaApi.completeUpload(uploadId, completeReq, completeIdemKey).execute();
            if (completeResp.code() == 401) {
                requeueForLater(item);
                return false;
            }
            if (completeResp.code() == 413) {
                markFailed(item, ERROR_TOO_LARGE);
                return true;
            }
            if (completeResp.code() == 415) {
                markFailed(item, ERROR_UNSUPPORTED_MEDIA_TYPE);
                return true;
            }
            if (!completeResp.isSuccessful()) {
                if (isRetryableHttpCode(completeResp.code())) {
                    requeueForLater(item);
                } else {
                    markFailed(item, extractApiErrorCode(completeResp, ERROR_UPLOAD_REJECTED));
                }
                return true;
            }
            if (completeResp.body() == null || completeResp.body().getData() == null) {
                markFailed(item, ERROR_INVALID_PHOTO_RESPONSE);
                return true;
            }

            JsonObject photoData = completeResp.body().getData();
            String photoId = getString(photoData, "id");
            String remoteStatus = getString(photoData, "status");
            if (photoId == null || photoId.trim().isEmpty()) {
                markFailed(item, ERROR_INVALID_PHOTO_RESPONSE);
                return true;
            }
            if ("FAILED".equalsIgnoreCase(remoteStatus)) {
                String err = getString(photoData, "errorCode");
                markFailed(item, (err != null && !err.trim().isEmpty()) ? err.trim() : ERROR_PROCESSING_FAILED);
                return true;
            }
            item.setRemotePhotoId(photoId.trim());
            item.setStatus("READY".equalsIgnoreCase(remoteStatus)
                    ? PendingUploadEntity.STATUS_READY
                    : PendingUploadEntity.STATUS_PROCESSING);
            item.setErrorCode(null);
            item.setUpdatedAtMs(System.currentTimeMillis());
            dao.update(item);
        } catch (IOException offlineOrTimeout) {
            requeueForLater(item);
        }
        return true;
    }

    private void requeueForLater(@NonNull PendingUploadEntity item) {
        item.setStatus(PendingUploadEntity.STATUS_QUEUED);
        item.setRetryCount(item.getRetryCount() + 1);
        item.setUpdatedAtMs(System.currentTimeMillis());
        dao.update(item);
    }

    private void markFailed(@NonNull PendingUploadEntity item, @NonNull String code) {
        item.setStatus(PendingUploadEntity.STATUS_FAILED);
        item.setErrorCode(code);
        item.setUpdatedAtMs(System.currentTimeMillis());
        dao.update(item);
    }

    public static boolean isSupportedMimeType(@Nullable String mimeType) {
        return "image/jpeg".equalsIgnoreCase(mimeType) || "image/png".equalsIgnoreCase(mimeType);
    }

    @NonNull
    public static String computeSha256Base64(@NonNull File file) {
        try (FileInputStream fis = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = fis.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
            return Base64.getEncoder().encodeToString(digest.digest());
        } catch (Exception e) {
            throw new IllegalStateException("Unable to compute SHA-256 for upload file", e);
        }
    }

    @NonNull
    private static byte[] readAllBytes(@NonNull File file) throws IOException {
        byte[] bytes = new byte[(int) file.length()];
        try (FileInputStream fis = new FileInputStream(file)) {
            int offset = 0;
            while (offset < bytes.length) {
                int r = fis.read(bytes, offset, bytes.length - offset);
                if (r < 0) break;
                offset += r;
            }
        }
        return bytes;
    }

    public static boolean isRetryableHttpCode(int httpCode) {
        return httpCode == 408 || httpCode == 429 || httpCode >= 500;
    }

    @NonNull
    private static String extractApiErrorCode(
            @NonNull retrofit2.Response<?> response, @NonNull String fallback) {
        try {
            if (response.errorBody() != null) {
                String raw = response.errorBody().string();
                JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
                if (root != null && root.has("error") && root.get("error").isJsonObject()) {
                    String code = getString(root.getAsJsonObject("error"), "code");
                    if (code != null && !code.trim().isEmpty()) {
                        return code.trim();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    @Nullable
    private static String getString(@NonNull JsonObject obj, @NonNull String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return null;
        }
        return obj.get(key).getAsString();
    }
}
