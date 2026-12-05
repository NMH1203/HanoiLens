package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.Collections;
import java.util.List;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.data.repository.DestinationRepository;

/** P07: heritage search. Only the newest query may publish results, so a slow old response never overwrites it. */
public class SearchViewModel extends BaseViewModel {

    private static final int PAGE_SIZE = 30;

    private final DestinationRepository repository;
    private final MutableLiveData<List<DestinationEntity>> results = new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<Boolean> fromCache = new MutableLiveData<>(false);
    private final MutableLiveData<String> submittedQuery = new MutableLiveData<>("");
    private int generation = 0;
    private String lastQuery = "";

    public SearchViewModel(@NonNull Application application) {
        super(application);
        this.repository = new DestinationRepository(application);
    }

    public LiveData<List<DestinationEntity>> getResults() {
        return results;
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
            submittedQuery.setValue("");
            return;
        }
        isLoading.setValue(true);
        repository.loadPage(null, query, null, PAGE_SIZE, new DestinationRepository.PageCallback() {
            @Override
            public void onSuccess(List<DestinationEntity> items, String nextCursor, boolean hasMore, boolean cached) {
                if (thisGeneration != generation) return;
                isLoading.setValue(false);
                fromCache.setValue(cached);
                results.setValue(items);
                submittedQuery.setValue(query);
            }

            @Override
            public void onError() {
                if (thisGeneration != generation) return;
                isLoading.setValue(false);
                results.setValue(Collections.emptyList());
                submittedQuery.setValue(query);
                errorMessage.setValue("error");
            }
        });
    }

    public void retry() {
        search(lastQuery);
    }
}
