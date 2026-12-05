package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.List;
import vn.edu.usth.hanoilens.data.model.DestinationDetailDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.repository.DestinationRepository;

/** P10: one heritage (detail + landmarks). A failing landmark list does not hide the heritage itself. */
public class HeritagePreviewViewModel extends BaseViewModel {

    private final DestinationRepository repository;
    private final MutableLiveData<DestinationDetailDto> detail = new MutableLiveData<>();
    private final MutableLiveData<List<LandmarkDto>> landmarks = new MutableLiveData<>();
    private final MutableLiveData<Boolean> landmarksFailed = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> notFound = new MutableLiveData<>(false);

    private String destinationId;

    public HeritagePreviewViewModel(@NonNull Application application) {
        super(application);
        this.repository = new DestinationRepository(application);
    }

    /** Safe to call on every onViewCreated: it only loads once per ViewModel (or after an explicit retry). */
    public void init(@NonNull String id) {
        if (id.equals(destinationId)) return;
        destinationId = id;
        loadDetail();
    }

    public LiveData<DestinationDetailDto> getDetail() {
        return detail;
    }

    public LiveData<List<LandmarkDto>> getLandmarks() {
        return landmarks;
    }

    public LiveData<Boolean> getLandmarksFailed() {
        return landmarksFailed;
    }

    public LiveData<Boolean> getNotFound() {
        return notFound;
    }

    public void retry() {
        if (destinationId == null) return;
        if (detail.getValue() == null) {
            loadDetail();
        } else {
            loadLandmarks();
        }
    }

    public void retryLandmarks() {
        loadLandmarks();
    }

    private void loadDetail() {
        isLoading.setValue(true);
        errorMessage.setValue(null);
        notFound.setValue(false);
        repository.loadDetail(destinationId, new DestinationRepository.DetailCallback() {
            @Override
            public void onSuccess(DestinationDetailDto result) {
                isLoading.setValue(false);
                detail.setValue(result);
                loadLandmarks();
            }

            @Override
            public void onError(boolean wasNotFound) {
                isLoading.setValue(false);
                if (wasNotFound) {
                    notFound.setValue(true);
                } else {
                    errorMessage.setValue("error");
                }
            }
        });
    }

    private void loadLandmarks() {
        landmarksFailed.setValue(false);
        repository.loadLandmarks(destinationId, new DestinationRepository.LandmarksCallback() {
            @Override
            public void onSuccess(List<LandmarkDto> result) {
                landmarks.setValue(result);
            }

            @Override
            public void onError() {
                landmarksFailed.setValue(true);
            }
        });
    }
}
