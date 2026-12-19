package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.io.File;
import java.util.concurrent.atomic.AtomicLong;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.repository.CameraMediaRepository;
import vn.edu.usth.hanoilens.data.repository.VisitRepository;

/**
 * MVVM ViewModel for {@code CameraCaptureFragment} (P21 / Task T25).
 *
 * <p>Manages the active visit context (either bound from parent {@code HeritageExploreFragment}
 * or fetched standalone via {@code GET /v1/visits/active}), CameraX UI controls (flash, lens,
 * zoom pills), and upload + thumbnail polling state.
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

    public static final float ZOOM_ULTRA_WIDE = 0.5f;
    public static final float ZOOM_DEFAULT = 1.0f;
    public static final float ZOOM_TELE = 2.0f;

    private final CameraMediaRepository cameraMediaRepository;
    private final VisitRepository visitRepository;

    private final MutableLiveData<CaptureState> captureState = new MutableLiveData<>(CaptureState.IDLE);
    private final MutableLiveData<Boolean> hasActiveVisitLive = new MutableLiveData<>(false);
    private final MutableLiveData<String> latestThumbnailUrl = new MutableLiveData<>(null);
    private final MutableLiveData<String> latestPhotoId = new MutableLiveData<>(null);
    private final MutableLiveData<String> statusErrorCode = new MutableLiveData<>(null);
    private final MutableLiveData<Integer> flashMode = new MutableLiveData<>(ImageCapture.FLASH_MODE_OFF);
    private final MutableLiveData<Integer> lensFacing = new MutableLiveData<>(CameraSelector.LENS_FACING_BACK);
    private final MutableLiveData<Float> selectedZoomRatio = new MutableLiveData<>(ZOOM_DEFAULT);

    private final AtomicLong captureSequence = new AtomicLong(0L);

    @Nullable private String activeVisitId;
    @Nullable private String activeDestinationId;
    @NonNull private String activeDestinationName = "";
    @NonNull private String activeLocationPrecision = "DESTINATION";

    public CameraCaptureViewModel(@NonNull Application application) {
        super(application);
        this.cameraMediaRepository = new CameraMediaRepository(application);
        this.visitRepository = new VisitRepository(application);
    }

    public LiveData<CaptureState> getCaptureState() {
        return captureState;
    }

    public LiveData<Boolean> getHasActiveVisit() {
        return hasActiveVisitLive;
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

    public LiveData<Integer> getFlashMode() {
        return flashMode;
    }

    public LiveData<Integer> getLensFacing() {
        return lensFacing;
    }

    public LiveData<Float> getSelectedZoomRatio() {
        return selectedZoomRatio;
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
            activeVisitId = null;
            activeDestinationId = null;
            activeDestinationName = "";
            hasActiveVisitLive.postValue(false);
            captureState.postValue(CaptureState.NO_ACTIVE_VISIT);
            return;
        }

        activeVisitId = visit.getId().trim();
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

        hasActiveVisitLive.postValue(true);
        CaptureState current = captureState.getValue();
        if (current == null || current == CaptureState.NO_ACTIVE_VISIT || current == CaptureState.IDLE) {
            captureState.postValue(CaptureState.IDLE);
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
        // Reset zoom preset to 1x when switching cameras.
        selectedZoomRatio.setValue(ZOOM_DEFAULT);
    }

    public void selectZoomRatio(float ratio) {
        selectedZoomRatio.setValue(ratio);
    }

    public void onCaptureStarted() {
        statusErrorCode.postValue(null);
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
        statusErrorCode.postValue(null);
        captureState.postValue(CaptureState.UPLOADING);

        cameraMediaRepository.sanitizeUploadAndPoll(
                photoFile,
                visitId,
                activeDestinationId,
                activeLocationPrecision,
                createProgressCallback(seq)
        );
    }

    /** Re-polls the latest photo if a previous poll timed out while the backend was still processing. */
    public void refreshLatestPhotoStatus() {
        String photoId = latestPhotoId.getValue();
        if (photoId == null || photoId.trim().isEmpty()) {
            return;
        }
        final long seq = captureSequence.incrementAndGet();
        statusErrorCode.postValue(null);
        captureState.postValue(CaptureState.PROCESSING);
        cameraMediaRepository.pollPhotoAsync(photoId, null, null, createProgressCallback(seq));
    }

    @NonNull
    private CameraMediaRepository.UploadProgressCallback createProgressCallback(final long seq) {
        return new CameraMediaRepository.UploadProgressCallback() {
            @Override
            public void onUploading(@NonNull String localId) {
                if (captureSequence.get() == seq) {
                    captureState.postValue(CaptureState.UPLOADING);
                }
            }

            @Override
            public void onProcessing(@NonNull String photoId) {
                if (captureSequence.get() == seq) {
                    latestPhotoId.postValue(photoId);
                    captureState.postValue(CaptureState.PROCESSING);
                }
            }

            @Override
            public void onReady(@NonNull String photoId, @NonNull String thumbnailUrl) {
                if (captureSequence.get() == seq) {
                    latestPhotoId.postValue(photoId);
                    latestThumbnailUrl.postValue(thumbnailUrl);
                    statusErrorCode.postValue(null);
                    captureState.postValue(CaptureState.READY);
                }
            }

            @Override
            public void onProcessingTimeout(@NonNull String photoId) {
                if (captureSequence.get() == seq) {
                    latestPhotoId.postValue(photoId);
                    captureState.postValue(CaptureState.PROCESSING);
                }
            }

            @Override
            public void onQueuedOffline(@NonNull String localId) {
                if (captureSequence.get() == seq) {
                    captureState.postValue(CaptureState.QUEUED_OFFLINE);
                }
            }

            @Override
            public void onError(@NonNull String errorCode) {
                if (captureSequence.get() == seq) {
                    statusErrorCode.postValue(errorCode);
                    captureState.postValue(CaptureState.FAILED);
                }
            }
        };
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        cameraMediaRepository.shutdown();
    }
}
