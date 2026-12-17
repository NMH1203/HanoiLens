package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.EventDto;
import vn.edu.usth.hanoilens.data.repository.EventRepository;

/** State of the event list (P12), the Explore Hanoi event strip and one event detail (P13). */
public class EventsViewModel extends BaseViewModel {

    private static final int PAGE_SIZE = 20;

    private final EventRepository repository;
    private final MutableLiveData<List<EventDto>> events = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<EventDto> event = new MutableLiveData<>();
    private final List<EventDto> loaded = new ArrayList<>();
    private String nextCursor;
    private boolean hasMore;
    private boolean pageInFlight;

    public EventsViewModel(@NonNull Application application) {
        super(application);
        this.repository = new EventRepository(application);
    }

    public LiveData<List<EventDto>> getEvents() { return events; }
    public LiveData<EventDto> getEvent() { return event; }

    /** Loads the first page; the list is replaced when it arrives. */
    public void refresh() {
        nextCursor = null;
        hasMore = false;
        loadPage(true);
    }

    /** Loads the first page only if nothing has been loaded yet (re-entering the screen keeps the list). */
    public void loadIfNeeded() {
        if (loaded.isEmpty() && !pageInFlight) {
            refresh();
        }
    }

    public void loadMore() {
        if (hasMore && !pageInFlight) {
            loadPage(false);
        }
    }

    private void loadPage(final boolean replace) {
        pageInFlight = true;
        isLoading.setValue(true);
        errorMessage.setValue(null);
        repository.getEvents(replace ? null : nextCursor, PAGE_SIZE, new EventRepository.Result<EventRepository.Page>() {
            @Override
            public void onSuccess(EventRepository.Page page) {
                pageInFlight = false;
                if (replace) {
                    loaded.clear();
                }
                loaded.addAll(page.items);
                nextCursor = page.nextCursor;
                hasMore = page.hasMore;
                events.setValue(ongoingFirst(loaded));
                isLoading.setValue(false);
            }

            @Override
            public void onError(String code) {
                pageInFlight = false;
                isLoading.setValue(false);
                errorMessage.setValue(getApplication().getString(
                        EventRepository.NETWORK.equals(code) ? R.string.evt_network_error : R.string.evt_load_error));
            }
        });
    }

    public void loadEvent(String eventId) {
        isLoading.setValue(true);
        errorMessage.setValue(null);
        repository.getEvent(eventId, new EventRepository.Result<EventDto>() {
            @Override
            public void onSuccess(EventDto value) {
                event.setValue(value);
                isLoading.setValue(false);
            }

            @Override
            public void onError(String code) {
                isLoading.setValue(false);
                errorMessage.setValue(getApplication().getString(EventRepository.NOT_FOUND.equals(code)
                        ? R.string.evt_gone                                   // A6: the event was withdrawn
                        : R.string.evt_load_error));
            }
        });
    }

    /** P12: one list, ongoing events first, then by start time (the server already orders by start). */
    static List<EventDto> ongoingFirst(List<EventDto> source) {
        List<EventDto> sorted = new ArrayList<>(source);
        sorted.sort(Comparator
                .comparingInt((EventDto e) -> EventDto.ONGOING.equals(e.getStatus()) ? 0 : 1)
                .thenComparing(e -> e.start() == null ? Instant.MAX : e.start()));
        return sorted;
    }
}
