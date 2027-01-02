package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.Collections;
import java.util.List;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.data.model.EventDto;
import vn.edu.usth.hanoilens.data.repository.DestinationRepository;
import vn.edu.usth.hanoilens.data.repository.EventRepository;

/** P07: heritage + event search. Only the newest query may publish results, so a slow old response never overwrites it. */
public class SearchViewModel extends BaseViewModel {

    private static final int PAGE_SIZE = 30;
    private static final int EVENT_LIMIT = 10;

    private final DestinationRepository repository;
    private final EventRepository eventRepository;
    private final MutableLiveData<List<DestinationEntity>> results = new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<List<EventDto>> eventResults = new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<Boolean> fromCache = new MutableLiveData<>(false);
    private final MutableLiveData<String> submittedQuery = new MutableLiveData<>("");
    private int generation = 0;
    private String lastQuery = "";

    public SearchViewModel(@NonNull Application application) {
        super(application);
        this.repository = new DestinationRepository(application);
        this.eventRepository = new EventRepository(application);
    }

    public LiveData<List<DestinationEntity>> getResults() {
        return results;
    }

    public LiveData<List<EventDto>> getEventResults() {
        return eventResults;
    }

    public LiveData<Boolean> getFromCache() {
        return fromCache;
    }

    /** The query the current results (or error) belong to; empty means "nothing searched yet". */
    public LiveData<String> getSubmittedQuery() {
        return submittedQuery;
    }

    public void search(String rawQuery) {
        final String query = rawQuery == null ? "" : rawQuery.trim();
        lastQuery = query;
        final int thisGeneration = ++generation;
        errorMessage.setValue(null);
        if (query.isEmpty()) {
            isLoading.setValue(false);
            fromCache.setValue(false);
            results.setValue(Collections.emptyList());
            eventResults.setValue(Collections.emptyList());
            submittedQuery.setValue("");
            return;
        }
        isLoading.setValue(true);
        final SearchBatch batch = new SearchBatch(query);

        repository.loadPage(null, query, null, PAGE_SIZE, new DestinationRepository.PageCallback() {
            @Override
            public void onSuccess(List<DestinationEntity> items, String nextCursor, boolean hasMore, boolean cached) {
                if (thisGeneration != generation) return;
                batch.destDone = true;
                batch.destFailed = false;
                fromCache.setValue(cached);
                results.setValue(items);
                finishIfReady(batch);
            }

            @Override
            public void onError() {
                if (thisGeneration != generation) return;
                batch.destDone = true;
                batch.destFailed = true;
                results.setValue(Collections.emptyList());
                finishIfReady(batch);
            }
        });

        eventRepository.searchEvents(query, EVENT_LIMIT, new EventRepository.Result<EventRepository.Page>() {
            @Override
            public void onSuccess(EventRepository.Page value) {
                if (thisGeneration != generation) return;
                batch.eventsDone = true;
                batch.eventsFailed = false;
                eventResults.setValue(value.items);
                finishIfReady(batch);
            }

            @Override
            public void onError(String code) {
                if (thisGeneration != generation) return;
                batch.eventsDone = true;
                batch.eventsFailed = true;
                eventResults.setValue(Collections.emptyList());
                finishIfReady(batch);
            }
        });
    }

    private void finishIfReady(SearchBatch batch) {
        if (!batch.destDone || !batch.eventsDone) {
            return;
        }
        isLoading.setValue(false);
        submittedQuery.setValue(batch.query);
        List<DestinationEntity> dests = results.getValue();
        List<EventDto> evs = eventResults.getValue();
        boolean hasAny = (dests != null && !dests.isEmpty()) || (evs != null && !evs.isEmpty());
        if (batch.destFailed && batch.eventsFailed && !hasAny) {
            errorMessage.setValue("error");
        }
    }

    public void retry() {
        search(lastQuery);
    }

    private static final class SearchBatch {
        final String query;
        boolean destDone;
        boolean destFailed;
        boolean eventsDone;
        boolean eventsFailed;

        SearchBatch(String query) {
            this.query = query;
        }
    }
}
