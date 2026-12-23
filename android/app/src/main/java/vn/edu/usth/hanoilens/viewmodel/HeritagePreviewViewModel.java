package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.List;
import vn.edu.usth.hanoilens.data.model.DestinationDetailDto;
import vn.edu.usth.hanoilens.data.model.EndVisitResponseDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.repository.DestinationRepository;
import vn.edu.usth.hanoilens.data.repository.VisitRepository;
import vn.edu.usth.hanoilens.util.ConsumableEvent;

/** P10: one heritage (detail + landmarks). A failing landmark list does not hide the heritage itself. */
public class HeritagePreviewViewModel extends BaseViewModel {

    private final DestinationRepository repository;
    private final VisitRepository visitRepository;
    private final MutableLiveData<DestinationDetailDto> detail = new MutableLiveData<>();
    private final MutableLiveData<List<LandmarkDto>> landmarks = new MutableLiveData<>();
    private final MutableLiveData<Boolean> landmarksFailed = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> notFound = new MutableLiveData<>(false);
    private final MutableLiveData<VisitDto> openVisit = new MutableLiveData<>();
    private final MutableLiveData<Boolean> endingVisit = new MutableLiveData<>(false);
    private final MutableLiveData<ConsumableEvent<Boolean>> endResult = new MutableLiveData<>();
    private int visitRequestVersion;

    private String destinationId;

    public HeritagePreviewViewModel(@NonNull Application application) {
        super(application);
        this.repository = new DestinationRepository(application);
        this.visitRepository = new VisitRepository(application);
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

    public LiveData<VisitDto> getOpenVisit() { return openVisit; }
    public LiveData<Boolean> getEndingVisit() { return endingVisit; }
    public LiveData<ConsumableEvent<Boolean>> getEndResult() { return endResult; }

    /** Refresh when returning from the map or the on-site page. */
    public void refreshOpenVisit() {
        if (Boolean.TRUE.equals(endingVisit.getValue())) return;
        int version = ++visitRequestVersion;
        visitRepository.getActiveVisit(new VisitRepository.Result<VisitDto>() {
            @Override
            public void onSuccess(VisitDto value) {
                if (version != visitRequestVersion) return;
                boolean open = value != null && (VisitDto.ACTIVE.equals(value.getStatus())
                        || VisitDto.PAUSED.equals(value.getStatus()));
                openVisit.setValue(open ? value : null);
            }

            @Override
            public void onError(String code, String message) {
                // Keep the last known visit available if the refresh fails.
            }
        });
    }

    /** End only the visit shown on this page. */
    public void endVisit(@NonNull String visitId) {
        VisitDto current = openVisit.getValue();
        if (Boolean.TRUE.equals(endingVisit.getValue()) || current == null
                || !current.isOpenForDestination(destinationId) || !visitId.equals(current.getId())) return;
        ++visitRequestVersion;
        endingVisit.setValue(true);
        visitRepository.end(visitId, null, new VisitRepository.Result<EndVisitResponseDto>() {
            @Override
            public void onSuccess(EndVisitResponseDto value) {
                openVisit.setValue(null);
                endingVisit.setValue(false);
                endResult.setValue(new ConsumableEvent<>(true));
            }

            @Override
            public void onError(String code, String message) {
                endingVisit.setValue(false);
                endResult.setValue(new ConsumableEvent<>(false));
                refreshOpenVisit();
            }
        });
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
