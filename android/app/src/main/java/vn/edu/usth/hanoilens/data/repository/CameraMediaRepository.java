package vn.edu.usth.hanoilens.data.repository;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import com.google.gson.JsonObject;
import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import retrofit2.Response;
import vn.edu.usth.hanoilens.data.api.ApiClient;
import vn.edu.usth.hanoilens.data.api.MediaApi;
import vn.edu.usth.hanoilens.data.local.AppDatabase;
import vn.edu.usth.hanoilens.data.local.PendingUploadDao;
import vn.edu.usth.hanoilens.data.local.PendingUploadEntity;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.PhotoDto;
import vn.edu.usth.hanoilens.util.ExifPrivacySanitizer;

/**
 * Coordinates the end-to-end camera capture media pipeline (Task T25):
 * <ol>
 *   <li>Strips sensitive GPS/device EXIF metadata locally via {@link ExifPrivacySanitizer} BEFORE hashing.</li>
 *   <li>Enqueues the sanitized file into {@link OfflineUploadQueueManager} (presigned PUT + complete).</li>
 *   <li>Polls {@code GET /v1/photos/{photoId}} until {@code READY} (thumbnail URL) or {@code FAILED},
 *       keeping the Room {@link PendingUploadEntity} linkage intact across timeouts, offline recovery,
 *       and Fragment/app recreation so local files are always cleaned up upon completion.</li>
 * </ol>
 *
 * <p>Security invariant: Presigned upload and thumbnail URLs are never logged.
 */
public class CameraMediaRepository {

    public static final long DEFAULT_UPLOAD_WAIT_INTERVAL_MS = 150L;
    public static final int DEFAULT_MAX_UPLOAD_WAIT_ATTEMPTS = 140; // ~21s
    public static final long DEFAULT_POLL_INTERVAL_MS = 1500L;
    public static final int DEFAULT_MAX_POLL_ATTEMPTS = 20; // ~30s

    public static final String ERROR_SANITIZE_FAILED = "SANITIZE_FAILED";
    public static final String ERROR_PROCESSING_FAILED = "PROCESSING_FAILED";
    public static final String ERROR_UPLOAD_FAILED = "UPLOAD_FAILED";
    public static final String ERROR_INVALID_PHOTO_ID = "INVALID_PHOTO_ID";

    public interface FileSanitizer {
        void sanitize(@NonNull File file) throws IOException;
    }

    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    public interface UploadProgressCallback {
        void onUploading(@NonNull String localId);

        void onProcessing(@NonNull String photoId);

        void onReady(@NonNull String photoId, @NonNull String thumbnailUrl);

        void onProcessingTimeout(@NonNull String photoId);

        void onQueuedOffline(@NonNull String localId);

        void onError(@NonNull String errorCode);
    }

    public interface ThumbnailRefreshCallback {
        void onThumbnailRefreshed(@NonNull String photoId, @NonNull String thumbnailUrl);

        void onStillProcessing(@NonNull String photoId);

        void onRefreshFailed(@NonNull String errorCode);
    }

    private final OfflineUploadQueueManager queueManager;
    private final PendingUploadDao pendingUploadDao;
    private final MediaApi mediaApi;
    private final ExecutorService executor;
    private final FileSanitizer sanitizer;
    private final Sleeper sleeper;
    private final long uploadWaitIntervalMs;
    private final int maxUploadWaitAttempts;
    private final long pollIntervalMs;
    private final int maxPollAttempts;

    public CameraMediaRepository(@NonNull Context context) {
        Context app = context.getApplicationContext();
        this.queueManager = OfflineUploadQueueManager.getInstance(app);
        this.pendingUploadDao = AppDatabase.getDatabase(app).pendingUploadDao();
        this.mediaApi = ApiClient.getClient(app).create(MediaApi.class);
        this.executor = Executors.newCachedThreadPool();
        this.sanitizer = ExifPrivacySanitizer::sanitize;
        this.sleeper = Thread::sleep;
        this.uploadWaitIntervalMs = DEFAULT_UPLOAD_WAIT_INTERVAL_MS;
        this.maxUploadWaitAttempts = DEFAULT_MAX_UPLOAD_WAIT_ATTEMPTS;
        this.pollIntervalMs = DEFAULT_POLL_INTERVAL_MS;
        this.maxPollAttempts = DEFAULT_MAX_POLL_ATTEMPTS;
    }

    /** Constructor for deterministic JVM unit tests. */
    public CameraMediaRepository(
            @NonNull OfflineUploadQueueManager queueManager,
            @NonNull PendingUploadDao pendingUploadDao,
            @NonNull MediaApi mediaApi,
            @NonNull ExecutorService executor,
            @NonNull FileSanitizer sanitizer,
            @NonNull Sleeper sleeper,
            long uploadWaitIntervalMs,
            int maxUploadWaitAttempts,
            long pollIntervalMs,
            int maxPollAttempts) {
        this.queueManager = queueManager;
        this.pendingUploadDao = pendingUploadDao;
        this.mediaApi = mediaApi;
        this.executor = executor;
        this.sanitizer = sanitizer;
        this.sleeper = sleeper;
        this.uploadWaitIntervalMs = uploadWaitIntervalMs;
        this.maxUploadWaitAttempts = maxUploadWaitAttempts;
        this.pollIntervalMs = pollIntervalMs;
        this.maxPollAttempts = maxPollAttempts;
    }

    /** Observes Room upload records for a visit so UI recovers across offline sync and recreation. */
    @NonNull
    public LiveData<List<PendingUploadEntity>> observeVisitUploads(@NonNull String visitId) {
        return pendingUploadDao.observeByVisit(visitId);
    }

    /** Triggers a background drain of queued offline uploads. */
    public void triggerOfflineQueueDrain() {
        queueManager.drainQueueAsync();
    }

    /**
     * Runs client-side EXIF sanitization, enqueues the upload, waits for {@code completeUpload}
     * to return a {@code photoId}, and polls {@code GET /v1/photos/{photoId}} until {@code READY}.
     */
    @NonNull
    public Future<?> sanitizeUploadAndPoll(
            @NonNull File photoFile,
            @NonNull String visitId,
            @Nullable String destinationId,
            @Nullable String locationPrecision,
            @NonNull UploadProgressCallback callback) {
        return executor.submit(() -> executeUploadAndPollSync(
                photoFile, visitId, destinationId, locationPrecision, callback));
    }

    /**
     * Polls {@code GET /v1/photos/{photoId}} asynchronously while retaining the Room {@code localId}
     * linkage so status updates and local file cleanup always execute on completion.
     */
    @NonNull
    public Future<?> pollPhotoAsync(
            @NonNull String photoId,
            @Nullable String localId,
            @Nullable File tempFileToCleanup,
            @NonNull UploadProgressCallback callback) {
        return executor.submit(() -> pollPhotoUntilReadySync(photoId, localId, tempFileToCleanup, callback));
    }

    /** Fetches a fresh short-lived signed thumbnail URL via a single {@code GET /v1/photos/{photoId}}. */
    @NonNull
    public Future<?> fetchFreshThumbnailAsync(
            @NonNull String photoId,
            @Nullable String localId,
            @NonNull ThumbnailRefreshCallback callback) {
        return executor.submit(() -> fetchFreshThumbnailSync(photoId, localId, callback));
    }

    /** Synchronous single-shot thumbnail URL refresh (exposed for unit tests). */
    public void fetchFreshThumbnailSync(
            @Nullable String photoId,
            @Nullable String localId,
            @NonNull ThumbnailRefreshCallback callback) {
        if (photoId == null || photoId.trim().isEmpty()) {
            callback.onRefreshFailed(ERROR_INVALID_PHOTO_ID);
            return;
        }
        String safePhotoId = photoId.trim();
        try {
            Response<ApiResponse<JsonObject>> response = mediaApi.getPhoto(safePhotoId).execute();
            if (response.isSuccessful()
                    && response.body() != null
                    && response.body().getData() != null) {
                PhotoDto photo = PhotoDto.fromJson(response.body().getData());
                if (photo != null) {
                    if (PhotoDto.STATUS_READY.equalsIgnoreCase(photo.getStatus())) {
                        String thumbnailUrl = photo.resolveThumbnailUrl();
                        if (thumbnailUrl != null) {
                            updateRoomStatus(localId, PendingUploadEntity.STATUS_READY, null);
                            safeDeleteFile(resolveLocalFile(localId, null));
                            callback.onThumbnailRefreshed(safePhotoId, thumbnailUrl);
                            return;
                        }
                    } else if (PhotoDto.STATUS_PROCESSING.equalsIgnoreCase(photo.getStatus())) {
                        updateRoomStatus(localId, PendingUploadEntity.STATUS_PROCESSING, null);
                        callback.onStillProcessing(safePhotoId);
                        return;
                    } else if (PhotoDto.STATUS_FAILED.equalsIgnoreCase(photo.getStatus())) {
                        String errorCode = photo.getErrorCode() != null && !photo.getErrorCode().trim().isEmpty()
                                ? photo.getErrorCode().trim()
                                : ERROR_PROCESSING_FAILED;
                        updateRoomStatus(localId, PendingUploadEntity.STATUS_FAILED, errorCode);
                        safeDeleteFile(resolveLocalFile(localId, null));
                        callback.onRefreshFailed(errorCode);
                        return;
                    }
                }
            } else if (!response.isSuccessful() && !OfflineUploadQueueManager.isRetryableHttpCode(response.code())) {
                updateRoomStatus(localId, PendingUploadEntity.STATUS_FAILED, ERROR_PROCESSING_FAILED);
                safeDeleteFile(resolveLocalFile(localId, null));
            }
        } catch (IOException ignored) {
            // Fall through to refresh failure so UI offers retry.
        }
        callback.onRefreshFailed(ERROR_PROCESSING_FAILED);
    }

    /** Synchronous pipeline entry point (exposed for unit tests). */
    public void executeUploadAndPollSync(
            @NonNull File photoFile,
            @NonNull String visitId,
            @Nullable String destinationId,
            @Nullable String locationPrecision,
            @NonNull UploadProgressCallback callback) {
        try {
            // 1. Strip sensitive GPS/device EXIF BEFORE computing SHA-256 and uploading.
            sanitizer.sanitize(photoFile);
        } catch (IOException ex) {
            safeDeleteFile(photoFile);
            callback.onError(ERROR_SANITIZE_FAILED);
            return;
        }

        // 2. Enqueue into Room-backed OfflineUploadQueueManager (computes SHA-256 on sanitized bytes).
        String capturedAtIso = Instant.now().toString();
        PendingUploadEntity enqueued = queueManager.enqueuePhoto(
                photoFile, visitId, destinationId, "image/jpeg", capturedAtIso, locationPrecision);
        String localId = enqueued.getLocalId();

        if (PendingUploadEntity.STATUS_FAILED.equals(enqueued.getStatus())) {
            safeDeleteFile(photoFile);
            String code = enqueued.getErrorCode() != null ? enqueued.getErrorCode() : ERROR_UPLOAD_FAILED;
            callback.onError(code);
            return;
        }

        callback.onUploading(localId);

        // 3. Wait for the queue worker to finish createUpload -> presigned PUT -> completeUpload.
        String remotePhotoId = null;
        for (int attempt = 0; attempt < maxUploadWaitAttempts; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            PendingUploadEntity current = pendingUploadDao.findById(localId);
            if (current != null) {
                String status = current.getStatus();
                if (PendingUploadEntity.STATUS_FAILED.equals(status)) {
                    safeDeleteFile(photoFile);
                    String code = current.getErrorCode() != null ? current.getErrorCode() : ERROR_UPLOAD_FAILED;
                    callback.onError(code);
                    return;
                }
                if (PendingUploadEntity.STATUS_PROCESSING.equals(status)
                        || PendingUploadEntity.STATUS_READY.equals(status)) {
                    String candidateId = current.getRemotePhotoId();
                    if (candidateId == null || candidateId.trim().isEmpty()) {
                        updateRoomStatus(localId, PendingUploadEntity.STATUS_FAILED, ERROR_INVALID_PHOTO_ID);
                        safeDeleteFile(photoFile);
                        callback.onError(ERROR_INVALID_PHOTO_ID);
                        return;
                    }
                    remotePhotoId = candidateId.trim();
                    break;
                }
                if (PendingUploadEntity.STATUS_QUEUED.equals(status) && current.getRetryCount() > 0) {
                    // Offline or transient network failure; OfflineUploadQueueManager keeps it queued.
                    callback.onQueuedOffline(localId);
                    return;
                }
            }
            if (!sleepQuietly(uploadWaitIntervalMs)) {
                return;
            }
        }

        if (remotePhotoId == null) {
            callback.onQueuedOffline(localId);
            return;
        }

        // 4. Poll GET /v1/photos/{photoId} until thumbnail is READY or server marks FAILED.
        callback.onProcessing(remotePhotoId);
        pollPhotoUntilReadySync(remotePhotoId, localId, photoFile, callback);
    }

    /** Synchronous polling loop against {@code GET /v1/photos/{photoId}}. */
    public void pollPhotoUntilReadySync(
            @Nullable String photoId,
            @Nullable String localId,
            @Nullable File tempFileToCleanup,
            @NonNull UploadProgressCallback callback) {
        File fileToCleanup = resolveLocalFile(localId, tempFileToCleanup);
        if (photoId == null || photoId.trim().isEmpty()) {
            updateRoomStatus(localId, PendingUploadEntity.STATUS_FAILED, ERROR_INVALID_PHOTO_ID);
            safeDeleteFile(fileToCleanup);
            callback.onError(ERROR_INVALID_PHOTO_ID);
            return;
        }
        String safePhotoId = photoId.trim();

        for (int attempt = 0; attempt < maxPollAttempts; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            try {
                Response<ApiResponse<JsonObject>> response = mediaApi.getPhoto(safePhotoId).execute();
                if (response.isSuccessful()
                        && response.body() != null
                        && response.body().getData() != null) {
                    PhotoDto photo = PhotoDto.fromJson(response.body().getData());
                    if (photo != null) {
                        if (PhotoDto.STATUS_READY.equalsIgnoreCase(photo.getStatus())) {
                            String thumbnailUrl = photo.resolveThumbnailUrl();
                            if (thumbnailUrl != null) {
                                updateRoomStatus(localId, PendingUploadEntity.STATUS_READY, null);
                                safeDeleteFile(fileToCleanup);
                                callback.onReady(safePhotoId, thumbnailUrl);
                                return;
                            }
                        } else if (PhotoDto.STATUS_FAILED.equalsIgnoreCase(photo.getStatus())) {
                            String errorCode = photo.getErrorCode() != null && !photo.getErrorCode().trim().isEmpty()
                                    ? photo.getErrorCode().trim()
                                    : ERROR_PROCESSING_FAILED;
                            updateRoomStatus(localId, PendingUploadEntity.STATUS_FAILED, errorCode);
                            safeDeleteFile(fileToCleanup);
                            callback.onError(errorCode);
                            return;
                        }
                    }
                } else if (!response.isSuccessful()
                        && !OfflineUploadQueueManager.isRetryableHttpCode(response.code())) {
                    updateRoomStatus(localId, PendingUploadEntity.STATUS_FAILED, ERROR_PROCESSING_FAILED);
                    safeDeleteFile(fileToCleanup);
                    callback.onError(ERROR_PROCESSING_FAILED);
                    return;
                }
            } catch (IOException ignored) {
                // Transient network hiccup while polling; retry until maxPollAttempts.
            }

            if (attempt + 1 < maxPollAttempts && !sleepQuietly(pollIntervalMs)) {
                return;
            }
        }

        // Preserve Room record + localFilePath on timeout so resumed polling cleans up on completion.
        callback.onProcessingTimeout(safePhotoId);
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    @Nullable
    private File resolveLocalFile(@Nullable String localId, @Nullable File explicitFile) {
        if (explicitFile != null) {
            return explicitFile;
        }
        if (localId == null || localId.trim().isEmpty()) {
            return null;
        }
        PendingUploadEntity existing = pendingUploadDao.findById(localId);
        if (existing != null && !existing.getLocalFilePath().trim().isEmpty()) {
            return new File(existing.getLocalFilePath());
        }
        return null;
    }

    private void updateRoomStatus(
            @Nullable String localId, @NonNull String status, @Nullable String errorCode) {
        if (localId == null || localId.trim().isEmpty()) {
            return;
        }
        PendingUploadEntity existing = pendingUploadDao.findById(localId);
        if (existing != null) {
            existing.setStatus(status);
            existing.setErrorCode(errorCode);
            existing.setUpdatedAtMs(System.currentTimeMillis());
            pendingUploadDao.update(existing);
        }
    }

    private boolean sleepQuietly(long millis) {
        if (millis <= 0L) {
            return true;
        }
        try {
            sleeper.sleep(millis);
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static void safeDeleteFile(@Nullable File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}
