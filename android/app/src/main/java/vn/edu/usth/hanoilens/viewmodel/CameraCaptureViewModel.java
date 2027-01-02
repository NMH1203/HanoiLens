package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;
import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import vn.edu.usth.hanoilens.data.local.PendingUploadEntity;
import vn.edu.usth.hanoilens.data.model.LandmarkDetailDto;
import vn.edu.usth.hanoilens.data.model.RecognitionResultDto;
import vn.edu.usth.hanoilens.data.model.UnlockLandmarkResponseDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.repository.AiRepository;
import vn.edu.usth.hanoilens.data.repository.CameraMediaRepository;
import vn.edu.usth.hanoilens.data.repository.VisitRepository;
import vn.edu.usth.hanoilens.util.ConsumableEvent;

/**
 * MVVM ViewModel for {@code CameraCaptureFragment} (P21 / Task T25).
 *
 * <p>Manages the active visit context (either bound from parent {@code HeritageExploreFragment}
 * or fetched standalone via {@code GET /v1/visits/active}), CameraX UI controls (flash, lens,
 * zoom pills), Room-backed upload state recovery, automatic polling resumption when offline
 * uploads complete or the screen recreates, and signed thumbnail URL refresh on load failure.
 */
public class CameraCaptureViewModel extends BaseViewModel {

    public enum CaptureState {
        IDLE,
        NO_ACTIVE_VISIT,
        CAPTURING,
        UPLOADING,
        PROCESSING,
        READY,
        QUEUED_OFFLINE,
        FAILED
    }

    /** Visual state of the P22b post-capture AI recognition waiting overlay. */
    public enum RecognitionWaitState {
        HIDDEN,
        SAVING_PHOTO,
        ANALYZING_AI,
        SLOW_NETWORK
    }

    public static final float ZOOM_ULTRA_WIDE = 0.5f;
    public static final float ZOOM_DEFAULT = 1.0f;
    public static final float ZOOM_TELE = 2.0f;
    public static final long SLOW_NETWORK_THRESHOLD_MS = 5000L;

    public static final class LandmarkUnlockCelebration {
        @NonNull public final String landmarkId;
        @NonNull public final String landmarkName;
        @Nullable public final String destinationId;
        @NonNull public final String destinationName;
        @Nullable public final String stampArtworkUrl;
        public final float confidence;
        @Nullable public final String photoUri;
        public final boolean newlyUnlocked;

        public LandmarkUnlockCelebration(
                @NonNull String landmarkId,
                @NonNull String landmarkName,
                @Nullable String destinationId,
                @NonNull String destinationName,
                @Nullable String stampArtworkUrl,
                float confidence,
                @Nullable String photoUri,
                boolean newlyUnlocked) {
            this.landmarkId = landmarkId;
            this.landmarkName = landmarkName;
            this.destinationId = destinationId;
            this.destinationName = destinationName;
            this.stampArtworkUrl = stampArtworkUrl;
            this.confidence = confidence;
            this.photoUri = photoUri;
            this.newlyUnlocked = newlyUnlocked;
        }
    }

    private final CameraMediaRepository cameraMediaRepository;
    private final VisitRepository visitRepository;
    private final AiRepository aiRepository;

    private final MutableLiveData<String> activeVisitIdLive = new MutableLiveData<>(null);
    private final LiveData<List<PendingUploadEntity>> visitUploads;

    private final MutableLiveData<CaptureState> captureState = new MutableLiveData<>(CaptureState.IDLE);
    private final MutableLiveData<Boolean> hasActiveVisitLive = new MutableLiveData<>(false);
    private final MutableLiveData<String> latestThumbnailUrl = new MutableLiveData<>(null);
    private final MutableLiveData<String> latestPhotoId = new MutableLiveData<>(null);
    private final MutableLiveData<String> statusErrorCode = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> processingTimedOut = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> thumbnailLoadFailed = new MutableLiveData<>(false);
    private final MutableLiveData<Integer> flashMode = new MutableLiveData<>(ImageCapture.FLASH_MODE_OFF);
    private final MutableLiveData<Integer> lensFacing = new MutableLiveData<>(CameraSelector.LENS_FACING_BACK);
    private final MutableLiveData<Float> selectedZoomRatio = new MutableLiveData<>(ZOOM_DEFAULT);
    private final MutableLiveData<RecognitionWaitState> recognitionWaitState =
            new MutableLiveData<>(RecognitionWaitState.HIDDEN);
    private final MutableLiveData<String> capturedPreviewPath = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> photoSavedDuringWait = new MutableLiveData<>(false);
    private final MutableLiveData<ConsumableEvent<Boolean>> recognitionUnknownNotice =
            new MutableLiveData<>();
    private final MutableLiveData<ConsumableEvent<LandmarkUnlockCelebration>> autoUnlockNavigation =
            new MutableLiveData<>();

    private final AtomicLong captureSequence = new AtomicLong(0L);
    private final AtomicReference<String> activePollingPhotoId = new AtomicReference<>(null);
    private final AtomicReference<String> activeThumbnailFetchPhotoId = new AtomicReference<>(null);
    private final Set<String> timedOutPhotoIds = ConcurrentHashMap.newKeySet();
    private final Set<String> autoRecognizedPhotoIds = ConcurrentHashMap.newKeySet();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    @Nullable private Runnable slowNetworkRunnable;

    @Nullable private String activeVisitId;
    @Nullable private String activeDestinationId;
    @NonNull private String activeDestinationName = "";
    @NonNull private String activeLocationPrecision = "DESTINATION";

    @Nullable private volatile String activeLocalId;
    @Nullable private volatile String activeLocalFilePath;
    @Nullable private volatile String initialCapturePath;
    private volatile long activeLocalCreatedAtMs = 0L;
    private volatile boolean thumbnailRefreshAttempted = false;

    public CameraCaptureViewModel(@NonNull Application application) {
        super(application);
        this.cameraMediaRepository = new CameraMediaRepository(application);
        this.visitRepository = new VisitRepository(application);
        this.aiRepository = new AiRepository(application);
        this.visitUploads = Transformations.switchMap(activeVisitIdLive, visitId -> {
            if (visitId == null || visitId.trim().isEmpty()) {
                return new MutableLiveData<>(Collections.emptyList());
            }
            return cameraMediaRepository.observeVisitUploads(visitId);
        });
    }

    public LiveData<CaptureState> getCaptureState() {
        return captureState;
    }

    public LiveData<Boolean> getHasActiveVisit() {
        return hasActiveVisitLive;
    }

    public LiveData<List<PendingUploadEntity>> getVisitUploads() {
        return visitUploads;
    }

    public LiveData<String> getLatestThumbnailUrl() {
        return latestThumbnailUrl;
    }

    public LiveData<String> getLatestPhotoId() {
        return latestPhotoId;
    }

    public LiveData<String> getStatusErrorCode() {
        return statusErrorCode;
    }

    public LiveData<Boolean> getProcessingTimedOut() {
        return processingTimedOut;
    }

    public LiveData<Boolean> getThumbnailLoadFailed() {
        return thumbnailLoadFailed;
    }

    public LiveData<Integer> getFlashMode() {
        return flashMode;
    }

    public LiveData<Integer> getLensFacing() {
        return lensFacing;
    }

    public LiveData<Float> getSelectedZoomRatio() {
        return selectedZoomRatio;
    }

    public LiveData<ConsumableEvent<LandmarkUnlockCelebration>> getAutoUnlockNavigation() {
        return autoUnlockNavigation;
    }

    public LiveData<RecognitionWaitState> getRecognitionWaitState() {
        return recognitionWaitState;
    }

    public LiveData<String> getCapturedPreviewPath() {
        return capturedPreviewPath;
    }

    public LiveData<Boolean> getPhotoSavedDuringWait() {
        return photoSavedDuringWait;
    }

    public LiveData<ConsumableEvent<Boolean>> getRecognitionUnknownNotice() {
        return recognitionUnknownNotice;
    }

    /** Pure transition helper: advances SAVING_PHOTO to ANALYZING_AI while preserving SLOW_NETWORK. */
    @NonNull
    public static RecognitionWaitState nextStateOnPhotoReady(@Nullable RecognitionWaitState current) {
        if (current == RecognitionWaitState.SLOW_NETWORK) {
            return RecognitionWaitState.SLOW_NETWORK;
        }
        return RecognitionWaitState.ANALYZING_AI;
    }

    /** Pure transition helper: upgrades active waiting states to SLOW_NETWORK after threshold. */
    @NonNull
    public static RecognitionWaitState nextStateOnSlowTimer(@Nullable RecognitionWaitState current) {
        if (current == RecognitionWaitState.SAVING_PHOTO || current == RecognitionWaitState.ANALYZING_AI) {
            return RecognitionWaitState.SLOW_NETWORK;
        }
        return current == null ? RecognitionWaitState.HIDDEN : current;
    }

    /** Dismisses the P22b waiting overlay and ignores late AI results for the cancelled capture. */
    public void cancelRecognitionWait() {
        captureSequence.incrementAndGet();
        cancelSlowNetworkTimer();
        recognitionWaitState.postValue(RecognitionWaitState.HIDDEN);
        photoSavedDuringWait.postValue(false);
        CaptureState current = captureState.getValue();
        if (current == CaptureState.CAPTURING
                || current == CaptureState.UPLOADING
                || current == CaptureState.PROCESSING) {
            captureState.postValue(CaptureState.IDLE);
        }
    }

    private void scheduleSlowNetworkTimer(final long seq) {
        cancelSlowNetworkTimer();
        Runnable task = () -> {
            if (captureSequence.get() != seq) {
                return;
            }
            RecognitionWaitState next = nextStateOnSlowTimer(recognitionWaitState.getValue());
            if (next != recognitionWaitState.getValue()) {
                recognitionWaitState.postValue(next);
            }
        };
        slowNetworkRunnable = task;
        mainHandler.postDelayed(task, SLOW_NETWORK_THRESHOLD_MS);
    }

    private void cancelSlowNetworkTimer() {
        if (slowNetworkRunnable != null) {
            mainHandler.removeCallbacks(slowNetworkRunnable);
            slowNetworkRunnable = null;
        }
    }

    public boolean hasActiveVisit() {
        return activeVisitId != null && !activeVisitId.trim().isEmpty();
    }

    @Nullable
    public String getActiveVisitId() {
        return activeVisitId;
    }

    @Nullable
    public String getActiveDestinationId() {
        return activeDestinationId;
    }

    @NonNull
    public String getActiveDestinationName() {
        return activeDestinationName;
    }

    @NonNull
    public String getActiveLocationPrecision() {
        return activeLocationPrecision;
    }

    /** Binds visit context provided by parent {@code HeritageExploreFragment}'s {@link VisitViewModel}. */
    public void bindVisitContext(@Nullable VisitDetailDto visit) {
        bindVisitDto(visit);
    }

    /** Loads the caller's active visit when {@code CameraCaptureFragment} is opened from bottom nav. */
    public void ensureActiveVisitLoaded() {
        if (hasActiveVisit()) {
            return;
        }
        isLoading.setValue(true);
        visitRepository.getActiveVisit(new VisitRepository.Result<VisitDto>() {
            @Override
            public void onSuccess(@Nullable VisitDto value) {
                isLoading.postValue(false);
                bindVisitDto(value);
            }

            @Override
            public void onError(String code, String message) {
                isLoading.postValue(false);
                if (!hasActiveVisit()) {
                    captureState.postValue(CaptureState.NO_ACTIVE_VISIT);
                }
            }
        });
    }

    private void bindVisitDto(@Nullable VisitDto visit) {
        if (visit == null || visit.getId() == null || visit.getId().trim().isEmpty()
                || VisitDto.ENDED.equalsIgnoreCase(visit.getStatus())) {
            if (activeVisitId != null) {
                resetVisitPhotoState();
            }
            activeVisitId = null;
            activeDestinationId = null;
            activeDestinationName = "";
            activeVisitIdLive.postValue(null);
            hasActiveVisitLive.postValue(false);
            captureState.postValue(CaptureState.NO_ACTIVE_VISIT);
            return;
        }

        String newVisitId = visit.getId().trim();
        boolean visitChanged = !newVisitId.equals(activeVisitId);
        activeVisitId = newVisitId;
        activeDestinationId = null;
        activeDestinationName = "";
        if (visit.getDestination() != null) {
            activeDestinationId = visit.getDestination().getId();
            activeDestinationName = visit.getDestination().getName() == null
                    ? "" : visit.getDestination().getName();
        }
        if (visit.getLocationPrecision() != null && !visit.getLocationPrecision().trim().isEmpty()) {
            activeLocationPrecision = visit.getLocationPrecision().trim();
        } else {
            activeLocationPrecision = "DESTINATION";
        }

        if (visitChanged) {
            resetVisitPhotoState();
            activeVisitIdLive.postValue(newVisitId);
            cameraMediaRepository.triggerOfflineQueueDrain();
            captureState.postValue(CaptureState.IDLE);
        }

        hasActiveVisitLive.postValue(true);
        CaptureState current = captureState.getValue();
        if (current == null || current == CaptureState.NO_ACTIVE_VISIT || current == CaptureState.IDLE) {
            captureState.postValue(CaptureState.IDLE);
        }
    }

    /**
     * Reconciles Room {@code pending_uploads} rows for the active visit so offline upload
     * completions, Fragment/app recreations, and processing photos recover automatically.
     */
    public void onVisitUploadsChanged(@Nullable List<PendingUploadEntity> uploads) {
        if (uploads == null || uploads.isEmpty()) {
            return;
        }
        // Do not overwrite an active shutter capture before its new Room record is inserted.
        if (captureState.getValue() == CaptureState.CAPTURING) {
            return;
        }

        PendingUploadEntity latest = uploads.get(0);
        if (!latest.getVisitId().equals(activeVisitId)) {
            return;
        }
        if (latest.getCreatedAtMs() < activeLocalCreatedAtMs) {
            return;
        }
        // The initial capture pipeline already owns polling for this file. Room takes over
        // after it queues offline or when the ViewModel is recreated.
        if (latest.getLocalFilePath().equals(initialCapturePath)) {
            return;
        }

        boolean switchedRecord = !latest.getLocalId().equals(activeLocalId);
        activeLocalId = latest.getLocalId();
        activeLocalFilePath = latest.getLocalFilePath();
        activeLocalCreatedAtMs = latest.getCreatedAtMs();

        String status = latest.getStatus();
        String remotePhotoId = latest.getRemotePhotoId() != null ? latest.getRemotePhotoId().trim() : "";

        if (PendingUploadEntity.STATUS_QUEUED.equals(status)) {
            if (switchedRecord) {
                clearDisplayedPhoto();
            }
            processingTimedOut.postValue(false);
            statusErrorCode.postValue(null);
            captureState.postValue(latest.getRetryCount() > 0
                    ? CaptureState.QUEUED_OFFLINE
                    : CaptureState.UPLOADING);
            return;
        }

        if (PendingUploadEntity.STATUS_UPLOADING.equals(status)) {
            if (switchedRecord) {
                clearDisplayedPhoto();
            }
            processingTimedOut.postValue(false);
            statusErrorCode.postValue(null);
            captureState.postValue(CaptureState.UPLOADING);
            return;
        }

        if (PendingUploadEntity.STATUS_PROCESSING.equals(status)) {
            if (remotePhotoId.isEmpty()) {
                clearDisplayedPhoto();
                statusErrorCode.postValue(CameraMediaRepository.ERROR_INVALID_PHOTO_ID);
                captureState.postValue(CaptureState.FAILED);
                return;
            }
            if (!remotePhotoId.equals(latestPhotoId.getValue())) {
                latestThumbnailUrl.postValue(null);
                thumbnailLoadFailed.postValue(false);
                thumbnailRefreshAttempted = false;
                latestPhotoId.postValue(remotePhotoId);
            }
            statusErrorCode.postValue(null);
            captureState.postValue(CaptureState.PROCESSING);
            resumePollingIfNeeded(remotePhotoId, latest.getLocalId(), latest.getLocalFilePath());
            return;
        }

        if (PendingUploadEntity.STATUS_READY.equals(status)) {
            if (remotePhotoId.isEmpty()) {
                return;
            }
            boolean photoChanged = !remotePhotoId.equals(latestPhotoId.getValue());
            if (photoChanged) {
                latestThumbnailUrl.postValue(null);
                thumbnailLoadFailed.postValue(false);
                thumbnailRefreshAttempted = false;
                latestPhotoId.postValue(remotePhotoId);
            }
            processingTimedOut.postValue(false);
            statusErrorCode.postValue(null);
            captureState.postValue(CaptureState.READY);

            // Recover fresh signed thumbnail URL after Fragment/app recreation.
            if ((photoChanged || latestThumbnailUrl.getValue() == null)
                    && !Boolean.TRUE.equals(thumbnailLoadFailed.getValue())) {
                fetchFreshThumbnailIfNeeded(remotePhotoId, latest.getLocalId());
            }
            return;
        }

        if (PendingUploadEntity.STATUS_FAILED.equals(status)) {
            if (switchedRecord || !remotePhotoId.equals(latestPhotoId.getValue())) {
                clearDisplayedPhoto();
            }
            processingTimedOut.postValue(false);
            statusErrorCode.postValue(latest.getErrorCode());
            captureState.postValue(CaptureState.FAILED);
        }
    }

    public void cycleFlashMode() {
        Integer current = flashMode.getValue();
        int next;
        if (current == null || current == ImageCapture.FLASH_MODE_OFF) {
            next = ImageCapture.FLASH_MODE_ON;
        } else if (current == ImageCapture.FLASH_MODE_ON) {
            next = ImageCapture.FLASH_MODE_AUTO;
        } else {
            next = ImageCapture.FLASH_MODE_OFF;
        }
        flashMode.setValue(next);
    }

    public void toggleCameraLens() {
        Integer current = lensFacing.getValue();
        int next = (current != null && current == CameraSelector.LENS_FACING_FRONT)
                ? CameraSelector.LENS_FACING_BACK
                : CameraSelector.LENS_FACING_FRONT;
        lensFacing.setValue(next);
        selectedZoomRatio.setValue(ZOOM_DEFAULT);
    }

    public void selectZoomRatio(float ratio) {
        selectedZoomRatio.setValue(ratio);
    }

    /** Clears previous thumbnail/photo state immediately so stale images are never shown during capture. */
    public void onCaptureStarted() {
        captureSequence.incrementAndGet();
        initialCapturePath = null;
        activeLocalId = null;
        activeLocalFilePath = null;
        activeLocalCreatedAtMs = System.currentTimeMillis();
        activePollingPhotoId.set(null);
        activeThumbnailFetchPhotoId.set(null);
        clearDisplayedPhoto();
        statusErrorCode.postValue(null);
        processingTimedOut.postValue(false);
        captureState.postValue(CaptureState.CAPTURING);
    }

    public void onCaptureFailed() {
        statusErrorCode.postValue("CAPTURE_FAILED");
        captureState.postValue(CaptureState.FAILED);
    }

    /**
     * Runs EXIF sanitization, presigned upload + completion, and {@code GET /v1/photos/{id}}
     * polling for a newly captured photo file.
     */
    public void uploadCapturedPhoto(@NonNull File photoFile) {
        String visitId = activeVisitId;
        if (visitId == null || visitId.trim().isEmpty()) {
            //noinspection ResultOfMethodCallIgnored
            photoFile.delete();
            captureState.postValue(CaptureState.NO_ACTIVE_VISIT);
            return;
        }

        final long seq = captureSequence.incrementAndGet();
        activePollingPhotoId.set(null);
        activeThumbnailFetchPhotoId.set(null);
        clearDisplayedPhoto();
        statusErrorCode.postValue(null);
        processingTimedOut.postValue(false);
        activeLocalFilePath = photoFile.getAbsolutePath();
        initialCapturePath = photoFile.getAbsolutePath();
        activeLocalCreatedAtMs = System.currentTimeMillis();
        capturedPreviewPath.postValue(photoFile.getAbsolutePath());
        photoSavedDuringWait.postValue(false);
        recognitionWaitState.postValue(RecognitionWaitState.SAVING_PHOTO);
        scheduleSlowNetworkTimer(seq);
        captureState.postValue(CaptureState.UPLOADING);

        cameraMediaRepository.sanitizeUploadAndPoll(
                photoFile,
                visitId,
                activeDestinationId,
                activeLocationPrecision,
                createProgressCallback(seq, photoFile.getAbsolutePath())
        );
    }

    /** Re-polls the latest photo after a timeout while keeping Room localId and file cleanup linked. */
    public void refreshLatestPhotoStatus() {
        String photoId = latestPhotoId.getValue();
        if (photoId == null || photoId.trim().isEmpty()) {
            cameraMediaRepository.triggerOfflineQueueDrain();
            return;
        }
        String trimmed = photoId.trim();
        timedOutPhotoIds.remove(trimmed);
        processingTimedOut.postValue(false);
        statusErrorCode.postValue(null);
        captureState.postValue(CaptureState.PROCESSING);
        startPolling(trimmed, activeLocalId, activeLocalFilePath);
    }

    /** Triggers offline queue drain when user taps the queued-offline status pill. */
    public void retryQueuedOfflineUploads() {
        cameraMediaRepository.triggerOfflineQueueDrain();
    }

    /** Called by Glide when thumbnail loading succeeds. */
    public void onThumbnailLoaded() {
        thumbnailLoadFailed.postValue(false);
        thumbnailRefreshAttempted = false;
    }

    /**
     * Called by Glide when thumbnail loading fails (e.g., expired presigned GET URL).
     * Automatically refreshes the signed URL once via {@code GET /v1/photos/{id}}; if it fails
     * again, surfaces a retryable failure state in the UI.
     */
    public void onThumbnailLoadFailed() {
        String photoId = latestPhotoId.getValue();
        if (!thumbnailRefreshAttempted && photoId != null && !photoId.trim().isEmpty()) {
            thumbnailRefreshAttempted = true;
            fetchFreshThumbnailIfNeeded(photoId.trim(), activeLocalId);
            return;
        }
        thumbnailLoadFailed.postValue(true);
    }

    /** User-triggered retry after a thumbnail load failure. */
    public void retryThumbnailLoad() {
        String photoId = latestPhotoId.getValue();
        if (photoId == null || photoId.trim().isEmpty()) {
            return;
        }
        thumbnailLoadFailed.postValue(false);
        thumbnailRefreshAttempted = true;
        activeThumbnailFetchPhotoId.set(null);
        fetchFreshThumbnailIfNeeded(photoId.trim(), activeLocalId);
    }

    private void resumePollingIfNeeded(
            @NonNull String photoId, @Nullable String localId, @Nullable String localFilePath) {
        if (timedOutPhotoIds.contains(photoId)) {
            processingTimedOut.postValue(true);
            return;
        }
        if (photoId.equals(activePollingPhotoId.get())) {
            return;
        }
        startPolling(photoId, localId, localFilePath);
    }

    private void startPolling(
            @NonNull String photoId, @Nullable String localId, @Nullable String localFilePath) {
        if (!activePollingPhotoId.compareAndSet(null, photoId)
                && !photoId.equals(activePollingPhotoId.get())) {
            activePollingPhotoId.set(photoId);
        }
        final long seq = captureSequence.incrementAndGet();
        File localFile = (localFilePath != null && !localFilePath.trim().isEmpty())
                ? new File(localFilePath)
                : null;
        cameraMediaRepository.pollPhotoAsync(
                photoId, localId, localFile, createProgressCallback(seq, localFilePath));
    }

    private void fetchFreshThumbnailIfNeeded(@NonNull String photoId, @Nullable String localId) {
        if (!activeThumbnailFetchPhotoId.compareAndSet(null, photoId)) {
            return;
        }
        final long seq = captureSequence.get();
        cameraMediaRepository.fetchFreshThumbnailAsync(photoId, localId,
                new CameraMediaRepository.ThumbnailRefreshCallback() {
                    @Override
                    public void onThumbnailRefreshed(@NonNull String refreshedId, @NonNull String thumbnailUrl) {
                        activeThumbnailFetchPhotoId.compareAndSet(photoId, null);
                        if (captureSequence.get() == seq && refreshedId.equals(latestPhotoId.getValue())) {
                            thumbnailLoadFailed.postValue(false);
                            latestThumbnailUrl.postValue(thumbnailUrl);
                            captureState.postValue(CaptureState.READY);
                        }
                    }

                    @Override
                    public void onStillProcessing(@NonNull String id) {
                        activeThumbnailFetchPhotoId.compareAndSet(photoId, null);
                        if (captureSequence.get() == seq) {
                            captureState.postValue(CaptureState.PROCESSING);
                            resumePollingIfNeeded(id, localId, activeLocalFilePath);
                        }
                    }

                    @Override
                    public void onRefreshFailed(@NonNull String errorCode) {
                        activeThumbnailFetchPhotoId.compareAndSet(photoId, null);
                        if (captureSequence.get() == seq && photoId.equals(latestPhotoId.getValue())) {
                            thumbnailLoadFailed.postValue(true);
                        }
                    }
                });
    }

    private void clearDisplayedPhoto() {
        latestThumbnailUrl.postValue(null);
        latestPhotoId.postValue(null);
        thumbnailLoadFailed.postValue(false);
        thumbnailRefreshAttempted = false;
    }

    private void resetVisitPhotoState() {
        captureSequence.incrementAndGet();
        cancelSlowNetworkTimer();
        initialCapturePath = null;
        activeLocalId = null;
        activeLocalFilePath = null;
        activeLocalCreatedAtMs = 0L;
        activePollingPhotoId.set(null);
        activeThumbnailFetchPhotoId.set(null);
        timedOutPhotoIds.clear();
        clearDisplayedPhoto();
        capturedPreviewPath.postValue(null);
        photoSavedDuringWait.postValue(false);
        recognitionWaitState.postValue(RecognitionWaitState.HIDDEN);
        processingTimedOut.postValue(false);
        statusErrorCode.postValue(null);
    }

    @NonNull
    private CameraMediaRepository.UploadProgressCallback createProgressCallback(
            final long seq, @Nullable final String localFilePath) {
        return new CameraMediaRepository.UploadProgressCallback() {
            @Override
            public void onUploading(@NonNull String localId) {
                if (captureSequence.get() == seq) {
                    activeLocalId = localId;
                    if (localFilePath != null) {
                        activeLocalFilePath = localFilePath;
                    }
                    captureState.postValue(CaptureState.UPLOADING);
                }
            }

            @Override
            public void onProcessing(@NonNull String photoId) {
                if (captureSequence.get() == seq) {
                    activePollingPhotoId.set(photoId);
                    latestPhotoId.postValue(photoId);
                    processingTimedOut.postValue(false);
                    captureState.postValue(CaptureState.PROCESSING);
                }
            }

            @Override
            public void onReady(@NonNull String photoId, @NonNull String thumbnailUrl) {
                activePollingPhotoId.compareAndSet(photoId, null);
                timedOutPhotoIds.remove(photoId);
                if (captureSequence.get() == seq) {
                    latestPhotoId.postValue(photoId);
                    thumbnailLoadFailed.postValue(false);
                    thumbnailRefreshAttempted = false;
                    processingTimedOut.postValue(false);
                    statusErrorCode.postValue(null);
                    latestThumbnailUrl.postValue(thumbnailUrl);
                    photoSavedDuringWait.postValue(true);
                    recognitionWaitState.postValue(nextStateOnPhotoReady(recognitionWaitState.getValue()));
                    captureState.postValue(CaptureState.READY);
                    triggerAutoRecognition(seq, photoId, thumbnailUrl);
                }
            }

            @Override
            public void onProcessingTimeout(@NonNull String photoId) {
                activePollingPhotoId.compareAndSet(photoId, null);
                timedOutPhotoIds.add(photoId);
                if (captureSequence.get() == seq) {
                    latestPhotoId.postValue(photoId);
                    processingTimedOut.postValue(true);
                    recognitionWaitState.postValue(RecognitionWaitState.SLOW_NETWORK);
                    captureState.postValue(CaptureState.PROCESSING);
                }
            }

            @Override
            public void onQueuedOffline(@NonNull String localId) {
                if (captureSequence.get() == seq) {
                    activeLocalId = localId;
                    cancelSlowNetworkTimer();
                    recognitionWaitState.postValue(RecognitionWaitState.HIDDEN);
                    processingTimedOut.postValue(false);
                    captureState.postValue(CaptureState.QUEUED_OFFLINE);
                    initialCapturePath = null;
                    // Room may have emitted the final upload state while the initial pipeline
                    // owned this file. Reconcile that value even if no further update arrives.
                    mainHandler.post(() -> {
                        if (captureSequence.get() == seq) {
                            onVisitUploadsChanged(visitUploads.getValue());
                        }
                    });
                }
            }

            @Override
            public void onError(@NonNull String errorCode) {
                if (captureSequence.get() == seq) {
                    activePollingPhotoId.set(null);
                    cancelSlowNetworkTimer();
                    recognitionWaitState.postValue(RecognitionWaitState.HIDDEN);
                    processingTimedOut.postValue(false);
                    statusErrorCode.postValue(errorCode);
                    captureState.postValue(CaptureState.FAILED);
                }
            }
        };
    }

    /** Automatically recognizes each newly captured photo and unlocks recognized landmarks. */
    private void triggerAutoRecognition(final long seq, @NonNull String photoId, @Nullable String thumbnailUrl) {
        if (!autoRecognizedPhotoIds.add(photoId)) {
            cancelSlowNetworkTimer();
            recognitionWaitState.postValue(RecognitionWaitState.HIDDEN);
            return;
        }
        aiRepository.recognizeLandmark(photoId, new AiRepository.CallbackResult<RecognitionResultDto>() {
            @Override
            public void onSuccess(@NonNull RecognitionResultDto result) {
                if (captureSequence.get() != seq) {
                    return;
                }
                if (!result.isRecognized()
                        || result.getLandmarkId() == null
                        || result.getLandmarkId().trim().isEmpty()) {
                    cancelSlowNetworkTimer();
                    recognitionWaitState.postValue(RecognitionWaitState.HIDDEN);
                    recognitionUnknownNotice.postValue(new ConsumableEvent<>(true));
                    return;
                }
                final String landmarkId = result.getLandmarkId().trim();
                final float confidence = (float) result.getConfidence();
                final String visitId = activeVisitId;
                if (visitId != null && !visitId.trim().isEmpty() && result.getId() != null) {
                    aiRepository.unlockVisitLandmark(visitId, landmarkId, result.getId(),
                            new AiRepository.CallbackResult<UnlockLandmarkResponseDto>() {
                                @Override
                                public void onSuccess(@NonNull UnlockLandmarkResponseDto data) {
                                    if (captureSequence.get() != seq) {
                                        return;
                                    }
                                    LandmarkDetailDto lm = data.getLandmark();
                                    String lmName = lm != null && lm.getName() != null ? lm.getName() : "";
                                    String destId = lm != null && lm.getDestinationId() != null
                                            ? lm.getDestinationId() : activeDestinationId;
                                    String artwork = data.getStampCollected() != null
                                            ? data.getStampCollected().getArtworkUrl() : null;
                                    boolean newlyUnlocked = data.getStampCollected() != null;
                                    if (lmName.isEmpty()) {
                                        fetchDetailAndEmitUnlock(seq, landmarkId, destId, artwork,
                                                confidence, thumbnailUrl, newlyUnlocked);
                                    } else {
                                        cancelSlowNetworkTimer();
                                        recognitionWaitState.postValue(RecognitionWaitState.HIDDEN);
                                        autoUnlockNavigation.postValue(new ConsumableEvent<>(
                                                new LandmarkUnlockCelebration(
                                                        landmarkId, lmName, destId, activeDestinationName,
                                                        artwork, confidence, thumbnailUrl, newlyUnlocked)));
                                    }
                                }

                                @Override
                                public void onError(@NonNull AiRepository.AiError error) {
                                    // Still show celebration + info even if visit unlock failed (e.g. different destination).
                                    fetchDetailAndEmitUnlock(seq, landmarkId, activeDestinationId, null,
                                            confidence, thumbnailUrl, false);
                                }
                            });
                } else {
                    fetchDetailAndEmitUnlock(seq, landmarkId, activeDestinationId, null,
                            confidence, thumbnailUrl, false);
                }
            }

            @Override
            public void onError(@NonNull AiRepository.AiError error) {
                if (captureSequence.get() == seq) {
                    cancelSlowNetworkTimer();
                    recognitionWaitState.postValue(RecognitionWaitState.HIDDEN);
                    recognitionUnknownNotice.postValue(new ConsumableEvent<>(true));
                }
            }
        });
    }

    private void fetchDetailAndEmitUnlock(
            final long seq,
            @NonNull String landmarkId,
            @Nullable String fallbackDestId,
            @Nullable String stampArtworkUrl,
            float confidence,
            @Nullable String photoUri,
            boolean newlyUnlocked) {
        aiRepository.getLandmarkDetail(landmarkId, new AiRepository.CallbackResult<LandmarkDetailDto>() {
            @Override
            public void onSuccess(@NonNull LandmarkDetailDto detail) {
                if (captureSequence.get() != seq) {
                    return;
                }
                cancelSlowNetworkTimer();
                recognitionWaitState.postValue(RecognitionWaitState.HIDDEN);
                String name = detail.getName() != null && !detail.getName().isEmpty()
                        ? detail.getName() : landmarkId;
                String destId = detail.getDestinationId() != null ? detail.getDestinationId() : fallbackDestId;
                autoUnlockNavigation.postValue(new ConsumableEvent<>(new LandmarkUnlockCelebration(
                        landmarkId, name, destId, activeDestinationName,
                        stampArtworkUrl, confidence, photoUri, newlyUnlocked)));
            }

            @Override
            public void onError(@NonNull AiRepository.AiError error) {
                if (captureSequence.get() == seq) {
                    cancelSlowNetworkTimer();
                    recognitionWaitState.postValue(RecognitionWaitState.HIDDEN);
                    recognitionUnknownNotice.postValue(new ConsumableEvent<>(true));
                }
            }
        });
    }

    @Override
    protected void onCleared() {
        cancelSlowNetworkTimer();
        super.onCleared();
        cameraMediaRepository.shutdown();
    }
}
