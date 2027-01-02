package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import vn.edu.usth.hanoilens.data.model.PhotoDto;
import vn.edu.usth.hanoilens.data.repository.PhotoMediaRepository;
import vn.edu.usth.hanoilens.data.repository.PhotoMediaRepository.ApiError;
import vn.edu.usth.hanoilens.util.SafePhotoSaver;

/**
 * ViewModel for P34 Photo Viewer (Task T56): manages swipeable photo list, silent signed-URL
 * refresh (at most once per photo per session), EXIF-verified gallery download (F10),
 * {@code DELETE /v1/photos/{photoId}}, and {@code PATCH /v1/photos/{photoId}} precision downgrade.
 */
public class PhotoViewerViewModel extends AndroidViewModel {

    public enum UiState {
        LOADING,
        READY,
        NOT_FOUND_404,
        OFFLINE,
        ERROR
    }

    private final PhotoMediaRepository repository;
    private final MutableLiveData<UiState> uiState = new MutableLiveData<>(UiState.LOADING);
    private final MutableLiveData<List<PhotoDto>> photos = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<Integer> currentIndex = new MutableLiveData<>(0);
    private final MutableLiveData<Boolean> busyAction = new MutableLiveData<>(false);
    private final MutableLiveData<String> toastEvent = new MutableLiveData<>();
    private final MutableLiveData<Boolean> deletedAndCloseEvent = new MutableLiveData<>(false);
    private final MutableLiveData<ApiError> lastError = new MutableLiveData<>();

    private final Set<String> refreshedOnceIds = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final List<Future<?>> activeTasks = new CopyOnWriteArrayList<>();
    private boolean initialized = false;

    public PhotoViewerViewModel(@NonNull Application application) {
        super(application);
        this.repository = new PhotoMediaRepository(application);
    }

    public LiveData<UiState> getUiState() {
        return uiState;
    }

    public LiveData<List<PhotoDto>> getPhotos() {
        return photos;
    }

    public LiveData<Integer> getCurrentIndex() {
        return currentIndex;
    }

    public LiveData<Boolean> getBusyAction() {
        return busyAction;
    }

    public LiveData<String> getToastEvent() {
        return toastEvent;
    }

    public void consumeToastEvent() {
        toastEvent.setValue(null);
    }

    public LiveData<Boolean> getDeletedAndCloseEvent() {
        return deletedAndCloseEvent;
    }

    public LiveData<ApiError> getLastError() {
        return lastError;
    }

    public void consumeLastError() {
        lastError.setValue(null);
    }

    @Nullable
    public PhotoDto getCurrentPhoto() {
        List<PhotoDto> list = photos.getValue();
        Integer idx = currentIndex.getValue();
        if (list == null || list.isEmpty() || idx == null || idx < 0 || idx >= list.size()) {
            return null;
        }
        return list.get(idx);
    }

    public void setCurrentIndex(int index) {
        List<PhotoDto> list = photos.getValue();
        if (list != null && index >= 0 && index < list.size()) {
            currentIndex.setValue(index);
        }
    }

    /**
     * Loads photos once per ViewModel lifecycle so rotation and back-stack returns from P35/P39
     * preserve the swiped photo list and {@code currentIndex}.
     */
    public void loadIfNeeded(@NonNull String targetPhotoId, @Nullable String visitId) {
        if (initialized || targetPhotoId.trim().isEmpty()) {
            return;
        }
        load(targetPhotoId, visitId);
    }

    /**
     * Loads photos for P34: when {@code visitId} is provided, fetches the visit's capture-ordered
     * gallery and focuses {@code targetPhotoId}; otherwise fetches {@code targetPhotoId} directly.
     */
    public void load(@NonNull String targetPhotoId, @Nullable String visitId) {
        initialized = true;
        uiState.setValue(UiState.LOADING);
        if (visitId != null && !visitId.trim().isEmpty()) {
            track(repository.getVisitPhotos(visitId.trim(), null, 50, new PhotoMediaRepository.ResultCallback<>() {
                @Override
                public void onSuccess(@NonNull List<PhotoDto> data) {
                    if (data.isEmpty()) {
                        loadSinglePhoto(targetPhotoId);
                        return;
                    }
                    int startIdx = 0;
                    for (int i = 0; i < data.size(); i++) {
                        if (targetPhotoId.equals(data.get(i).getId())) {
                            startIdx = i;
                            break;
                        }
                    }
                    photos.postValue(new ArrayList<>(data));
                    currentIndex.postValue(startIdx);
                    uiState.postValue(UiState.READY);
                }

                @Override
                public void onError(@NonNull ApiError error) {
                    // Fall back to loading the single target photo directly.
                    loadSinglePhoto(targetPhotoId);
                }
            }));
        } else {
            loadSinglePhoto(targetPhotoId);
        }
    }

    public void reloadCurrentPhoto() {
        PhotoDto current = getCurrentPhoto();
        if (current == null || current.getId() == null) {
            return;
        }
        reloadPhoto(current.getId());
    }

    /** Refreshes a specific photo (e.g. after returning from P35 edit save) and updates its page. */
    public void reloadPhoto(@NonNull String photoId) {
        if (photoId.trim().isEmpty()) {
            return;
        }
        refreshedOnceIds.remove(photoId);
        track(repository.getPhoto(photoId, new PhotoMediaRepository.ResultCallback<>() {
            @Override
            public void onSuccess(@NonNull PhotoDto updated) {
                replacePhotoInList(updated);
                uiState.postValue(UiState.READY);
            }

            @Override
            public void onError(@NonNull ApiError error) {
                if (error.httpCode == 404) {
                    uiState.postValue(UiState.NOT_FOUND_404);
                }
            }
        }));
    }

    /**
     * Silently refreshes an expired presigned GET URL at most once per photo ID so Glide image
     * loading recovers automatically without entering an infinite retry loop.
     */
    public void refreshExpiredPhotoOnce(@NonNull String photoId) {
        if (!refreshedOnceIds.add(photoId)) {
            return;
        }
        track(repository.getPhoto(photoId, new PhotoMediaRepository.ResultCallback<>() {
            @Override
            public void onSuccess(@NonNull PhotoDto updated) {
                replacePhotoInList(updated);
            }

            @Override
            public void onError(@NonNull ApiError error) {
                if (error.httpCode == 404) {
                    uiState.postValue(UiState.NOT_FOUND_404);
                }
            }
        }));
    }

    /** Downloads the displayed EXIF-stripped photo via an unlogged client and saves to Pictures/HanoiLens. */
    public void downloadCurrentPhoto(@NonNull String successToast, @NonNull String failureToast) {
        PhotoDto current = getCurrentPhoto();
        if (current == null || current.getId() == null) {
            return;
        }
        String url = current.resolveDisplayUrl();
        if (url == null) {
            toastEvent.setValue(failureToast);
            return;
        }
        busyAction.setValue(true);
        String fileName = "hanoilens_" + current.getId() + ".jpg";
        track(repository.downloadBinary(url, new PhotoMediaRepository.ResultCallback<>() {
            @Override
            public void onSuccess(@NonNull byte[] bytes) {
                try {
                    SafePhotoSaver.saveToGallery(getApplication(), bytes, fileName);
                    busyAction.postValue(false);
                    toastEvent.postValue(successToast);
                } catch (IOException ex) {
                    busyAction.postValue(false);
                    toastEvent.postValue(failureToast);
                }
            }

            @Override
            public void onError(@NonNull ApiError error) {
                busyAction.postValue(false);
                toastEvent.postValue(failureToast);
            }
        }));
    }

    public void deleteCurrentPhoto(@NonNull String deletedToast) {
        PhotoDto current = getCurrentPhoto();
        if (current == null || current.getId() == null) {
            return;
        }
        String photoId = current.getId();
        busyAction.setValue(true);
        track(repository.deletePhoto(photoId, new PhotoMediaRepository.ResultCallback<>() {
            @Override
            public void onSuccess(@NonNull Boolean deleted) {
                PhotoEditViewModel.clearStoredRecipesForPhoto(getApplication(), photoId);
                busyAction.postValue(false);
                toastEvent.postValue(deletedToast);
                List<PhotoDto> currentList = photos.getValue();
                if (currentList == null || currentList.size() <= 1) {
                    deletedAndCloseEvent.postValue(true);
                } else {
                    List<PhotoDto> remaining = new ArrayList<>();
                    for (PhotoDto p : currentList) {
                        if (!photoId.equals(p.getId())) {
                            remaining.add(p);
                        }
                    }
                    int idx = currentIndex.getValue() == null ? 0 : currentIndex.getValue();
                    int nextIdx = Math.min(idx, Math.max(0, remaining.size() - 1));
                    photos.postValue(remaining);
                    currentIndex.postValue(nextIdx);
                }
            }

            @Override
            public void onError(@NonNull ApiError error) {
                busyAction.postValue(false);
                lastError.postValue(error);
            }
        }));
    }

    public void updateCurrentPhotoPrecision(@NonNull String newPrecision, @NonNull String updatedToast) {
        PhotoDto current = getCurrentPhoto();
        if (current == null || current.getId() == null) {
            return;
        }
        busyAction.setValue(true);
        track(repository.patchPhotoLocationPrecision(
                current.getId(),
                newPrecision,
                new PhotoMediaRepository.ResultCallback<>() {
                    @Override
                    public void onSuccess(@NonNull PhotoDto updated) {
                        busyAction.postValue(false);
                        replacePhotoInList(updated);
                        toastEvent.postValue(updatedToast);
                    }

                    @Override
                    public void onError(@NonNull ApiError error) {
                        busyAction.postValue(false);
                        lastError.postValue(error);
                    }
                }));
    }

    private void loadSinglePhoto(@NonNull String photoId) {
        track(repository.getPhoto(photoId, new PhotoMediaRepository.ResultCallback<>() {
            @Override
            public void onSuccess(@NonNull PhotoDto data) {
                List<PhotoDto> single = new ArrayList<>(1);
                single.add(data);
                photos.postValue(single);
                currentIndex.postValue(0);
                uiState.postValue(UiState.READY);
            }

            @Override
            public void onError(@NonNull ApiError error) {
                lastError.postValue(error);
                if (error.httpCode == 404) {
                    uiState.postValue(UiState.NOT_FOUND_404);
                } else if (error.networkError) {
                    uiState.postValue(UiState.OFFLINE);
                } else {
                    uiState.postValue(UiState.ERROR);
                }
            }
        }));
    }

    private void replacePhotoInList(@NonNull PhotoDto updated) {
        List<PhotoDto> existing = photos.getValue();
        if (existing == null || existing.isEmpty()) {
            List<PhotoDto> single = new ArrayList<>(1);
            single.add(updated);
            photos.postValue(single);
            return;
        }
        List<PhotoDto> copy = new ArrayList<>(existing.size());
        boolean replaced = false;
        for (PhotoDto item : existing) {
            if (updated.getId() != null && updated.getId().equals(item.getId())) {
                copy.add(updated);
                replaced = true;
            } else {
                copy.add(item);
            }
        }
        if (!replaced) {
            copy.add(updated);
        }
        photos.postValue(copy);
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
        repository.shutdown();
    }
}
