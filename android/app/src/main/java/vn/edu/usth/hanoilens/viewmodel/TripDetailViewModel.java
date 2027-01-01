package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.DestinationStampsDto;
import vn.edu.usth.hanoilens.data.model.JournalPhotoDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.data.repository.JournalRepository;

/**
 * One trip (P33, P31): the visit itself, the landmarks of its heritage (to show which ones were opened), the photos
 * taken during it, and the user's stamp progress for that heritage. Photos and stamps are bonus blocks: if they cannot
 * be loaded the page still shows the trip.
 */
public class TripDetailViewModel extends BaseViewModel {

    private final JournalRepository repository;
    private final MutableLiveData<VisitDetailDto> visit = new MutableLiveData<>();
    private final MutableLiveData<List<LandmarkDto>> landmarks = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<List<JournalPhotoDto>> photos = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<DestinationStampsDto> stamps = new MutableLiveData<>();
    private String loadedVisitId;

    public TripDetailViewModel(@NonNull Application application) {
        super(application);
        this.repository = new JournalRepository(application);
    }

    public LiveData<VisitDetailDto> getVisit() { return visit; }
    public LiveData<List<LandmarkDto>> getLandmarks() { return landmarks; }
    public LiveData<List<JournalPhotoDto>> getPhotos() { return photos; }
    public LiveData<DestinationStampsDto> getStamps() { return stamps; }

    public void load(final String visitId) {
        if (visitId.equals(loadedVisitId) && visit.getValue() != null) {
            return;
        }
        loadedVisitId = visitId;
        isLoading.setValue(true);
        errorMessage.setValue(null);
        repository.getVisit(visitId, new JournalRepository.Result<VisitDetailDto>() {
            @Override
            public void onSuccess(final VisitDetailDto detail) {
                visit.setValue(detail);
                isLoading.setValue(false);
                if (detail.getDestination() != null) {
                    loadExtras(visitId, detail.getDestination().getId());
                }
            }

            @Override
            public void onError(String code) {
                loadedVisitId = null;
                isLoading.setValue(false);
                errorMessage.setValue(getApplication().getString(
                        JournalRepository.NOT_FOUND.equals(code) ? R.string.jr_trip_gone
                                : JournalRepository.NETWORK.equals(code) ? R.string.jr_network_error
                                : R.string.jr_load_error));
            }
        });
    }

    public void retry(String visitId) {
        loadedVisitId = null;
        load(visitId);
    }

    /** Refreshes the trip's photo grid silently (e.g. after returning from P34 edit/delete). */
    public void refreshPhotos(@NonNull String visitId) {
        repository.getPhotos(visitId, new JournalRepository.Result<JournalRepository.Page<JournalPhotoDto>>() {
            @Override
            public void onSuccess(JournalRepository.Page<JournalPhotoDto> page) {
                photos.setValue(page.items);
            }

            @Override
            public void onError(String code) {
                // Keep currently displayed photos when silent refresh fails.
            }
        });
    }

    private void loadExtras(String visitId, final String destinationId) {
        repository.getLandmarks(destinationId, new JournalRepository.Result<List<LandmarkDto>>() {
            @Override
            public void onSuccess(List<LandmarkDto> value) {
                landmarks.setValue(value);
            }

            @Override
            public void onError(String code) {
                landmarks.setValue(new ArrayList<LandmarkDto>());
            }
        });
        repository.getPhotos(visitId, new JournalRepository.Result<JournalRepository.Page<JournalPhotoDto>>() {
            @Override
            public void onSuccess(JournalRepository.Page<JournalPhotoDto> page) {
                photos.setValue(page.items);
            }

            @Override
            public void onError(String code) {
                photos.setValue(new ArrayList<JournalPhotoDto>());
            }
        });
        repository.getStamps(new JournalRepository.Result<List<DestinationStampsDto>>() {
            @Override
            public void onSuccess(List<DestinationStampsDto> value) {
                for (DestinationStampsDto group : value) {
                    if (group.getDestination() != null && destinationId.equals(group.getDestination().getId())) {
                        stamps.setValue(group);
                        return;
                    }
                }
            }

            @Override
            public void onError(String code) {
                // the stamp line is simply not shown
            }
        });
    }
}
