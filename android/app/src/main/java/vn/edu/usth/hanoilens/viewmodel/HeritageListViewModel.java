package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.data.repository.DestinationRepository;

/** P08: all heritages, cursor-paginated, filtered by area. */
public class HeritageListViewModel extends BaseViewModel {

    private static final int PAGE_SIZE = 10;

    private final DestinationRepository repository;
    private final MutableLiveData<List<DestinationEntity>> items = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<Boolean> hasMore = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> fromCache = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> loadMoreFailed = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> loaded = new MutableLiveData<>(false);

    private String area = null;
    private String nextCursor = null;
    private boolean loadingMore = false;
    private int generation = 0;

    public HeritageListViewModel(@NonNull Application application) {
        super(application);
        this.repository = new DestinationRepository(application);
        reload();
    }

    public LiveData<List<DestinationEntity>> getItems() {
        return items;
    }

    public LiveData<Boolean> getHasMore() {
        return hasMore;
    }

    public LiveData<Boolean> getFromCache() {
        return fromCache;
    }

    /** True after a "load more" request failed; the screen offers a retry snackbar. */
    public LiveData<Boolean> getLoadMoreFailed() {
        return loadMoreFailed;
    }

    /** True once the first page of the current filter finished (success or error). */
    public LiveData<Boolean> getLoaded() {
        return loaded;
    }

    @Nullable
    public String getArea() {
        return area;
    }

    public void setArea(@Nullable String newArea) {
        if (newArea == null ? area == null : newArea.equals(area)) return;
        area = newArea;
        reload();
    }

    public void reload() {
        final int thisGeneration = ++generation;
        nextCursor = null;
        loadingMore = false;
        loaded.setValue(false);
        loadMoreFailed.setValue(false);
        errorMessage.setValue(null);
        isLoading.setValue(true);
        items.setValue(new ArrayList<>());
        hasMore.setValue(false);
        repository.loadPage(area, null, null, PAGE_SIZE, new DestinationRepository.PageCallback() {
            @Override
            public void onSuccess(List<DestinationEntity> page, String cursor, boolean more, boolean cached) {
                if (thisGeneration != generation) return;
                isLoading.setValue(false);
                loaded.setValue(true);
                fromCache.setValue(cached);
                nextCursor = cursor;
                items.setValue(new ArrayList<>(page));
                hasMore.setValue(more);
            }

            @Override
            public void onError() {
                if (thisGeneration != generation) return;
                isLoading.setValue(false);
                loaded.setValue(true);
                errorMessage.setValue("error");
            }
        });
    }

    public void loadMore() {
        if (loadingMore || nextCursor == null || !Boolean.TRUE.equals(hasMore.getValue())) return;
        loadingMore = true;
        loadMoreFailed.setValue(false);
        final int thisGeneration = generation;
        repository.loadPage(area, null, nextCursor, PAGE_SIZE, new DestinationRepository.PageCallback() {
            @Override
            public void onSuccess(List<DestinationEntity> page, String cursor, boolean more, boolean cached) {
                if (thisGeneration != generation) return;
                loadingMore = false;
                nextCursor = cursor;
                List<DestinationEntity> merged = new ArrayList<>();
                List<DestinationEntity> current = items.getValue();
                if (current != null) merged.addAll(current);
                merged.addAll(page);
                items.setValue(merged);
                hasMore.setValue(more);
            }

            @Override
            public void onError() {
                if (thisGeneration != generation) return;
                loadingMore = false;
                loadMoreFailed.setValue(true);
            }
        });
    }
}
