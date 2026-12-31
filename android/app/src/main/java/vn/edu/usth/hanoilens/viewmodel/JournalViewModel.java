package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.JournalAlbumDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.repository.JournalRepository;

/** State of the Journal tab (P32): the user's trips (newest first) and their albums. */
public class JournalViewModel extends BaseViewModel {

    private static final int PAGE_SIZE = 20;

    private final JournalRepository repository;
    private final MutableLiveData<List<VisitDto>> trips = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<List<JournalAlbumDto>> albums = new MutableLiveData<>(new ArrayList<>());
    private final List<VisitDto> loaded = new ArrayList<>();
    private String nextCursor;
    private boolean hasMore;
    private boolean pageInFlight;
    private boolean firstLoadDone;

    public JournalViewModel(@NonNull Application application) {
        super(application);
        this.repository = new JournalRepository(application);
    }

    public LiveData<List<VisitDto>> getTrips() { return trips; }
    public LiveData<List<JournalAlbumDto>> getAlbums() { return albums; }

    /** Loads once; returning to the tab keeps the list. Use {@link #refresh()} to reload. */
    public void loadIfNeeded() {
        if (!firstLoadDone && !pageInFlight) {
            refresh();
        }
    }

    public void refresh() {
        firstLoadDone = true;
        nextCursor = null;
        hasMore = false;
        loadTrips(true);
        loadAlbums();
    }

    public void loadMore() {
        if (hasMore && !pageInFlight) {
            loadTrips(false);
        }
    }

    private void loadTrips(final boolean replace) {
        pageInFlight = true;
        isLoading.setValue(true);
        errorMessage.setValue(null);
        repository.getVisits(replace ? null : nextCursor, PAGE_SIZE,
                new JournalRepository.Result<JournalRepository.Page<VisitDto>>() {
                    @Override
                    public void onSuccess(JournalRepository.Page<VisitDto> page) {
                        pageInFlight = false;
                        if (replace) {
                            loaded.clear();
                        }
                        loaded.addAll(page.items);
                        nextCursor = page.nextCursor;
                        hasMore = page.hasMore;
                        trips.setValue(new ArrayList<>(loaded));
                        isLoading.setValue(false);
                    }

                    @Override
                    public void onError(String code) {
                        pageInFlight = false;
                        isLoading.setValue(false);
                        errorMessage.setValue(getApplication().getString(
                                JournalRepository.NETWORK.equals(code) ? R.string.jr_network_error : R.string.jr_load_error));
                    }
                });
    }

    /** Albums are a bonus block: when they cannot be loaded the section is simply left out. */
    private void loadAlbums() {
        repository.getAlbums(new JournalRepository.Result<JournalRepository.Page<JournalAlbumDto>>() {
            @Override
            public void onSuccess(JournalRepository.Page<JournalAlbumDto> page) {
                albums.setValue(page.items);
            }

            @Override
            public void onError(String code) {
                albums.setValue(new ArrayList<JournalAlbumDto>());
            }
        });
    }
}
