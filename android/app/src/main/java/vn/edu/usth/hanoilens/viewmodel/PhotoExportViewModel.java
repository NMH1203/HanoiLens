package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import android.net.Uri;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.ExportStatusDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.PhotoExportRequest;
import vn.edu.usth.hanoilens.data.repository.PhotoMediaRepository;
import vn.edu.usth.hanoilens.data.repository.PhotoMediaRepository.ApiError;
import vn.edu.usth.hanoilens.util.SafePhotoSaver;

/**
 * ViewModel for P39 Journey Stamp Export (Task T56):
 * <ul>
 *   <li>Caps selectable {@code locationPrecision} at the source photo's permitted ceiling.</li>
 *   <li>Submits {@code POST /v1/photos/{photoId}/exports} with {@code Idempotency-Key} and polls
 *       {@code GET /v1/exports/{exportId}} ({@code 1->2->4->8s}) until {@code READY} / {@code FAILED}.</li>
 *   <li>Downloads the exported JPEG via an unlogged client and runs {@link SafePhotoSaver}
 *       (strip + verify 0 EXIF GPS tags) prior to gallery save or {@code FileProvider} sharing.</li>
 * </ul>
 */
public class PhotoExportViewModel extends AndroidViewModel {

    public enum ExportUiState {
        IDLE,
        EXPORTING,
        READY,
        SAVING_OR_SHARING,
        FAILED
    }

    private final PhotoMediaRepository repository;
    private final boolean ownsRepository;

    private final MutableLiveData<String> selectedStyle = new MutableLiveData<>(PhotoEditModels.STYLE_POSTCARD);
    private final MutableLiveData<Set<String>> selectedFields = new MutableLiveData<>(new LinkedHashSet<>(Arrays.asList(
            PhotoEditModels.FIELD_DESTINATION,
            PhotoEditModels.FIELD_CAPTURED_AT,
            PhotoEditModels.FIELD_WEATHER
    )));
    private final MutableLiveData<String> maxAllowedPrecision = new MutableLiveData<>(PhotoEditModels.PRECISION_DESTINATION);
    private final MutableLiveData<String> selectedPrecision = new MutableLiveData<>(PhotoEditModels.PRECISION_DESTINATION);
    private final MutableLiveData<ExportUiState> exportState = new MutableLiveData<>(ExportUiState.IDLE);
    private final MutableLiveData<ExportStatusDto> readyExport = new MutableLiveData<>();
    private final MutableLiveData<ApiError> exportError = new MutableLiveData<>();
    private final MutableLiveData<String> toastEvent = new MutableLiveData<>();
    private final MutableLiveData<Uri> shareUriEvent = new MutableLiveData<>();

    private final List<Future<?>> activeTasks = new CopyOnWriteArrayList<>();
    private String photoId = "";
    @Nullable
    private String sourceVariantId;
    @Nullable
    private volatile String activeIdempotencyKey;
    private boolean initialized = false;
    @Nullable
    private volatile byte[] cachedExportBytes;

    public PhotoExportViewModel(@NonNull Application application) {
        super(application);
        this.repository = new PhotoMediaRepository(application);
        this.ownsRepository = true;
    }

    /** Constructor for deterministic JVM unit tests. */
    public PhotoExportViewModel(@NonNull Application application, @NonNull PhotoMediaRepository repository) {
        super(application);
        this.repository = repository;
        this.ownsRepository = false;
    }

    public LiveData<String> getSelectedStyle() {
        return selectedStyle;
    }

    public LiveData<Set<String>> getSelectedFields() {
        return selectedFields;
    }

    public LiveData<String> getMaxAllowedPrecision() {
        return maxAllowedPrecision;
    }

    public LiveData<String> getSelectedPrecision() {
        return selectedPrecision;
    }

    public LiveData<ExportUiState> getExportState() {
        return exportState;
    }

    public LiveData<ExportStatusDto> getReadyExport() {
        return readyExport;
    }

    public LiveData<ApiError> getExportError() {
        return exportError;
    }

    public void consumeExportError() {
        exportError.setValue(null);
    }

    public LiveData<String> getToastEvent() {
        return toastEvent;
    }

    public void consumeToastEvent() {
        toastEvent.setValue(null);
    }

    public LiveData<Uri> getShareUriEvent() {
        return shareUriEvent;
    }

    public void consumeShareUriEvent() {
        shareUriEvent.setValue(null);
    }

    /** Initializes export parameters once per ViewModel lifecycle so rotation preserves selections & READY state. */
    public void initIfNeeded(
            @NonNull String photoId,
            @Nullable String sourceVariantId,
            @Nullable String photoMaxPrecision) {
        if (initialized || photoId.trim().isEmpty()) {
            return;
        }
        init(photoId, sourceVariantId, photoMaxPrecision);
    }

    public void init(
            @NonNull String photoId,
            @Nullable String sourceVariantId,
            @Nullable String photoMaxPrecision) {
        this.initialized = true;
        this.photoId = photoId;
        this.sourceVariantId = sourceVariantId;
        String safeMax = (photoMaxPrecision != null && !photoMaxPrecision.trim().isEmpty())
                ? photoMaxPrecision.trim().toUpperCase(java.util.Locale.ROOT)
                : PhotoEditModels.PRECISION_DESTINATION;
        maxAllowedPrecision.setValue(safeMax);
        // Default selected precision to DESTINATION if permitted, otherwise the photo's ceiling.
        String initial = PhotoEditModels.isPrecisionAllowed(PhotoEditModels.PRECISION_DESTINATION, safeMax)
                ? PhotoEditModels.PRECISION_DESTINATION
                : safeMax;
        selectedPrecision.setValue(initial);
    }

    @NonNull
    public List<String> getAllowedPrecisions() {
        return PhotoEditModels.allowedPrecisionsFor(maxAllowedPrecision.getValue());
    }

    public void selectStyle(@NonNull String style) {
        if (style.equals(selectedStyle.getValue())) {
            return;
        }
        selectedStyle.setValue(style);
        activeIdempotencyKey = null;
        resetCompletedExport();
    }

    public void toggleField(@NonNull String field, boolean enabled) {
        Set<String> cur = selectedFields.getValue();
        boolean alreadyPresent = cur != null && cur.contains(field);
        if (alreadyPresent == enabled) {
            return;
        }
        Set<String> next = cur == null ? new LinkedHashSet<>() : new LinkedHashSet<>(cur);
        if (enabled) {
            next.add(field);
        } else {
            next.remove(field);
        }
        selectedFields.setValue(next);
        activeIdempotencyKey = null;
        resetCompletedExport();
    }

    /** Selects {@code precision} only if {@code precision <= photo's permitted ceiling}. */
    public boolean selectPrecision(@NonNull String precision) {
        String ceiling = maxAllowedPrecision.getValue();
        if (!PhotoEditModels.isPrecisionAllowed(precision, ceiling)) {
            return false;
        }
        if (precision.equalsIgnoreCase(selectedPrecision.getValue())) {
            return true;
        }
        selectedPrecision.setValue(precision);
        activeIdempotencyKey = null;
        resetCompletedExport();
        return true;
    }

    public void startExport(@NonNull String readyToast) {
        if (exportState.getValue() == ExportUiState.EXPORTING || photoId.isEmpty()) {
            return;
        }
        String style = selectedStyle.getValue() != null
                ? selectedStyle.getValue() : PhotoEditModels.STYLE_POSTCARD;
        Set<String> fields = selectedFields.getValue();
        List<String> fieldList = fields == null ? new ArrayList<>() : new ArrayList<>(fields);
        String precision = selectedPrecision.getValue() != null
                ? selectedPrecision.getValue() : PhotoEditModels.PRECISION_NONE;
        // Double-check ceiling client-side before transmitting
        if (!PhotoEditModels.isPrecisionAllowed(precision, maxAllowedPrecision.getValue())) {
            precision = maxAllowedPrecision.getValue() != null
                    ? maxAllowedPrecision.getValue() : PhotoEditModels.PRECISION_NONE;
        }

        PhotoExportRequest request = new PhotoExportRequest(
                sourceVariantId, style, fieldList, precision, 90);
        if (activeIdempotencyKey == null) {
            activeIdempotencyKey = UUID.randomUUID().toString();
        }
        exportState.setValue(ExportUiState.EXPORTING);
        cachedExportBytes = null;

        track(repository.submitExportAndPoll(
                photoId,
                request,
                activeIdempotencyKey,
                new PhotoMediaRepository.AsyncPollCallback<>() {
                    @Override
                    public void onSubmitted(@NonNull String jobId) {
                        // Continue polling L8
                    }

                    @Override
                    public void onReady(@NonNull ExportStatusDto result) {
                        activeIdempotencyKey = null;
                        readyExport.postValue(result);
                        exportState.postValue(ExportUiState.READY);
                        toastEvent.postValue(readyToast);
                    }

                    @Override
                    public void onError(@NonNull ApiError error) {
                        boolean retryable = error.networkError
                                || PhotoMediaRepository.CODE_POLL_TIMEOUT.equalsIgnoreCase(error.code);
                        if (!retryable) {
                            activeIdempotencyKey = null;
                        }
                        exportError.postValue(error);
                        exportState.postValue(ExportUiState.FAILED);
                    }
                }));
    }

    public void saveReadyExportToGallery(@NonNull String savedToast, @NonNull String failedToast) {
        ExportStatusDto ready = readyExport.getValue();
        if (ready == null || ready.getDownloadUrl() == null) {
            toastEvent.setValue(failedToast);
            return;
        }
        exportState.setValue(ExportUiState.SAVING_OR_SHARING);
        String fileName = "hanoilens_stamp_" + ready.getId() + ".jpg";
        byte[] cached = cachedExportBytes;
        if (cached != null) {
            track(repository.submitBackground(() ->
                    saveBytesToGallery(cached, fileName, savedToast, failedToast)));
            return;
        }
        track(repository.downloadBinary(ready.getDownloadUrl(), new PhotoMediaRepository.ResultCallback<>() {
            @Override
            public void onSuccess(@NonNull byte[] data) {
                cachedExportBytes = data;
                saveBytesToGallery(data, fileName, savedToast, failedToast);
            }

            @Override
            public void onError(@NonNull ApiError error) {
                exportState.postValue(ExportUiState.READY);
                toastEvent.postValue(failedToast);
            }
        }));
    }

    public void shareReadyExport(@NonNull String failedToast) {
        ExportStatusDto ready = readyExport.getValue();
        if (ready == null || ready.getDownloadUrl() == null) {
            toastEvent.setValue(failedToast);
            return;
        }
        exportState.setValue(ExportUiState.SAVING_OR_SHARING);
        String fileName = "hanoilens_share_" + ready.getId() + ".jpg";
        byte[] cached = cachedExportBytes;
        if (cached != null) {
            track(repository.submitBackground(() ->
                    prepareShare(cached, fileName, failedToast)));
            return;
        }
        track(repository.downloadBinary(ready.getDownloadUrl(), new PhotoMediaRepository.ResultCallback<>() {
            @Override
            public void onSuccess(@NonNull byte[] data) {
                cachedExportBytes = data;
                prepareShare(data, fileName, failedToast);
            }

            @Override
            public void onError(@NonNull ApiError error) {
                exportState.postValue(ExportUiState.READY);
                toastEvent.postValue(failedToast);
            }
        }));
    }

    private void saveBytesToGallery(
            @NonNull byte[] data,
            @NonNull String fileName,
            @NonNull String savedToast,
            @NonNull String failedToast) {
        try {
            SafePhotoSaver.saveToGallery(getApplication(), data, fileName);
            exportState.postValue(ExportUiState.READY);
            toastEvent.postValue(savedToast);
        } catch (IOException ex) {
            exportState.postValue(ExportUiState.READY);
            toastEvent.postValue(failedToast);
        }
    }

    private void prepareShare(@NonNull byte[] data, @NonNull String fileName, @NonNull String failedToast) {
        try {
            Uri uri = SafePhotoSaver.prepareShareUri(getApplication(), data, fileName);
            exportState.postValue(ExportUiState.READY);
            shareUriEvent.postValue(uri);
        } catch (IOException ex) {
            exportState.postValue(ExportUiState.READY);
            toastEvent.postValue(failedToast);
        }
    }

    private void resetCompletedExport() {
        if (exportState.getValue() == ExportUiState.READY || exportState.getValue() == ExportUiState.FAILED) {
            exportState.setValue(ExportUiState.IDLE);
            readyExport.setValue(null);
            cachedExportBytes = null;
        }
    }

    private void track(@NonNull Future<?> future) {
        activeTasks.add(future);
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        for (Future<?> f : activeTasks) {
            f.cancel(true);
        }
        activeTasks.clear();
        if (ownsRepository) {
            repository.shutdown();
        }
    }
}
