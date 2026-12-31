package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.DestinationStampsDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.repository.JournalRepository;

/** The caller's stamp collection (P15, P28): destinations with their heritage and landmark stamps. */
public class StampCollectionViewModel extends BaseViewModel {

    private final JournalRepository repository;
    private final MutableLiveData<List<DestinationStampsDto>> groups = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<Map<String, String>> landmarkNames = new MutableLiveData<>(new HashMap<>());
    private final Map<String, String> names = new HashMap<>();

    public StampCollectionViewModel(@NonNull Application application) {
        super(application);
        this.repository = new JournalRepository(application);
    }

    public LiveData<List<DestinationStampsDto>> getGroups() { return groups; }

    /** landmarkId -> display name, filled in as each destination's landmarks arrive (the stamp payload has no names). */
    public LiveData<Map<String, String>> getLandmarkNames() { return landmarkNames; }

    public void load() {
        isLoading.setValue(true);
        errorMessage.setValue(null);
        repository.getStamps(new JournalRepository.Result<List<DestinationStampsDto>>() {
            @Override
            public void onSuccess(List<DestinationStampsDto> value) {
                groups.setValue(value);
                isLoading.setValue(false);
                loadLandmarkNames(value);
            }

            @Override
            public void onError(String code) {
                isLoading.setValue(false);
                errorMessage.setValue(getApplication().getString(
                        JournalRepository.NETWORK.equals(code) ? R.string.jr_network_error : R.string.jr_load_error));
            }
        });
    }

    private void loadLandmarkNames(List<DestinationStampsDto> value) {
        for (DestinationStampsDto group : value) {
            if (group.getDestination() == null) {
                continue;
            }
            repository.getLandmarks(group.getDestination().getId(), new JournalRepository.Result<List<LandmarkDto>>() {
                @Override
                public void onSuccess(List<LandmarkDto> landmarks) {
                    for (LandmarkDto landmark : landmarks) {
                        names.put(landmark.getId(), landmark.getName());
                    }
                    landmarkNames.setValue(new HashMap<>(names));
                }

                @Override
                public void onError(String code) {
                    // stamps are labelled "Công trình n" instead
                }
            });
        }
    }

    /** Stamps collected / stamps in the catalogue, over every destination. */
    public int[] totals() {
        int collected = 0;
        int total = 0;
        List<DestinationStampsDto> value = groups.getValue();
        if (value != null) {
            for (DestinationStampsDto group : value) {
                collected += group.collected();
                total += group.total();
            }
        }
        return new int[] {collected, total};
    }
}
