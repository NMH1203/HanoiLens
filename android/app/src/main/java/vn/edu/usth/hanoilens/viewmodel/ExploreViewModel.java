package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.repository.DestinationRepository;
import vn.edu.usth.hanoilens.data.repository.VisitRepository;
import java.util.List;

public class ExploreViewModel extends BaseViewModel {

    private final DestinationRepository repository;
    private final VisitRepository visitRepository;
    private final LiveData<List<DestinationEntity>> destinations;

    /** The user's open visit (ACTIVE or PAUSED) for the "Tiếp tục chuyến đi" card; null when there is none. */
    private final MutableLiveData<VisitDto> openVisit = new MutableLiveData<>();
    /** Cached heritage of {@link #openVisit}, only used for the card's thumbnail. */
    private final LiveData<DestinationEntity> openVisitHeritage;

    public ExploreViewModel(@NonNull Application application) {
        super(application);
        this.repository = new DestinationRepository(application);
        this.visitRepository = new VisitRepository(application);
        this.destinations = repository.getCachedDestinations();
        this.openVisitHeritage = Transformations.switchMap(openVisit, visit -> {
            if (visit == null || visit.getDestination() == null || visit.getDestination().getId() == null) {
                return new MutableLiveData<DestinationEntity>((DestinationEntity) null);
            }
            return repository.getDestinationById(visit.getDestination().getId());
        });
    }

    public LiveData<List<DestinationEntity>> getDestinations() {
        return destinations;
    }

    public LiveData<VisitDto> getOpenVisit() {
        return openVisit;
    }

    public LiveData<DestinationEntity> getOpenVisitHeritage() {
        return openVisitHeritage;
    }

    public void refreshDestinations() {
        isLoading.setValue(true);
        errorMessage.setValue(null);
        repository.refreshDestinations(new DestinationRepository.RefreshCallback() {
            @Override
            public void onSuccess() {
                isLoading.postValue(false);
            }

            @Override
            public void onError() {
                isLoading.postValue(false);
                errorMessage.postValue(getApplication().getString(R.string.explore_load_error));
            }
        });
    }

    /**
     * Asks {@code GET /visits/active} whether the user has a visit to go back to. It is called every time the home
     * becomes visible again (e.g. after pausing a visit on P18). A failure just hides the card: the heritage list
     * must keep working without it, so this never touches {@link #errorMessage}.
     */
    public void refreshOpenVisit() {
        visitRepository.getActiveVisit(new VisitRepository.Result<VisitDto>() {
            @Override
            public void onSuccess(@Nullable VisitDto value) {
                boolean open = value != null
                        && (VisitDto.ACTIVE.equals(value.getStatus()) || VisitDto.PAUSED.equals(value.getStatus()));
                openVisit.setValue(open ? value : null);
            }

            @Override
            public void onError(String code, String message) {
                openVisit.setValue(null);
            }
        });
    }
}
