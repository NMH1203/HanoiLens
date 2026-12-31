package vn.edu.usth.hanoilens.data.repository;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.LiveData;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import vn.edu.usth.hanoilens.data.api.ApiClient;
import vn.edu.usth.hanoilens.data.api.DestinationApi;
import vn.edu.usth.hanoilens.data.local.AppDatabase;
import vn.edu.usth.hanoilens.data.local.DestinationDao;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.DestinationDetailDto;
import vn.edu.usth.hanoilens.data.model.DestinationDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.model.PaginationMetadata;
import vn.edu.usth.hanoilens.util.VietnameseSearch;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Repository bridging Room cache and Retrofit API for heritage destinations.
 * Follows Offline-first architecture.
 */
public class DestinationRepository {

    private static final ExecutorService DB_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private final DestinationDao destinationDao;
    private final DestinationApi destinationApi;

    public interface RefreshCallback {
        void onSuccess();
        void onError();
    }

    /** One page of the public catalogue; {@code fromCache} is true when the network failed and Room answered. */
    public interface PageCallback {
        void onSuccess(List<DestinationEntity> items, String nextCursor, boolean hasMore, boolean fromCache);
        void onError();
    }

    public interface DetailCallback {
        void onSuccess(DestinationDetailDto detail);
        /** @param notFound true when the heritage was removed or never existed (HTTP 404). */
        void onError(boolean notFound);
    }

    public interface LandmarksCallback {
        void onSuccess(List<LandmarkDto> landmarks);
        void onError();
    }

    public DestinationRepository(Context context) {
        AppDatabase db = AppDatabase.getDatabase(context);
        this.destinationDao = db.destinationDao();
        this.destinationApi = ApiClient.getClient(context).create(DestinationApi.class);
    }

    public LiveData<List<DestinationEntity>> getCachedDestinations() {
        return destinationDao.getAllDestinations();
    }

    public LiveData<DestinationEntity> getDestinationById(String id) {
        return destinationDao.getDestinationById(id);
    }

    public void refreshDestinations(final RefreshCallback callback) {
        destinationApi.getDestinations(null, 20, null, null, null, null, "FEATURED")
                .enqueue(new Callback<ApiResponse<List<DestinationDto>>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<List<DestinationDto>>> call,
                                           Response<ApiResponse<List<DestinationDto>>> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                            List<DestinationDto> dtos = response.body().getData();
                            // Only a complete answer may evict cached rows; a partial page says nothing about the rest.
                            PaginationMetadata pagination = response.body().getPagination();
                            final boolean completeCatalogue = pagination == null || !pagination.hasMore();
                            DB_EXECUTOR.execute(() -> {
                                try {
                                    List<DestinationEntity> entities = new ArrayList<>();
                                    long now = System.currentTimeMillis();
                                    for (DestinationDto dto : dtos) {
                                        entities.add(new DestinationEntity(
                                                dto.getId(),
                                                dto.getSlug(),
                                                dto.getName(),
                                                dto.getArea(),
                                                dto.getDistrict(),
                                                dto.getSummary(),
                                                dto.getCoverImageUrl(),
                                                dto.getBestTime(),
                                                dto.getEstimatedMinutes(),
                                                dto.getLandmarkCount(),
                                                dto.isFeatured(),
                                                now
                                        ));
                                    }
                                    destinationDao.insertAll(entities);
                                    if (completeCatalogue && !entities.isEmpty()) {
                                        // Everything the server still lists was just re-stamped with `now`.
                                        destinationDao.deleteCachedBefore(now);
                                    }
                                    notifySuccess(callback);
                                } catch (RuntimeException exception) {
                                    notifyError(callback);
                                }
                            });
                        } else {
                            notifyError(callback);
                        }
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<List<DestinationDto>>> call, Throwable t) {
                        notifyError(callback);
                    }
                });
    }

    /**
     * Loads one page of {@code GET /destinations} and caches it. {@code search} and {@code area} may be null.
     * On a network failure for the first page (cursor == null) the Room cache answers instead (UI_DESIGN N4).
     */
    public void loadPage(final String area, final String search, final String cursor, int limit,
                         final PageCallback callback) {
        final String cleanSearch = search == null || search.trim().isEmpty() ? null : search.trim();
        destinationApi.getDestinations(cursor, limit, area, null, null, cleanSearch, "FEATURED")
                .enqueue(new Callback<ApiResponse<List<DestinationDto>>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<List<DestinationDto>>> call,
                                           Response<ApiResponse<List<DestinationDto>>> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                            final List<DestinationEntity> items = toEntities(response.body().getData());
                            PaginationMetadata pagination = response.body().getPagination();
                            final String next = pagination == null ? null : pagination.getNextCursor();
                            final boolean more = pagination != null && pagination.hasMore();
                            DB_EXECUTOR.execute(() -> {
                                try {
                                    destinationDao.insertAll(items);
                                } catch (RuntimeException ignored) {
                                    // The cache is best effort; the page itself is still valid.
                                }
                                MAIN_HANDLER.post(() -> callback.onSuccess(items, next, more, false));
                            });
                        } else {
                            fallbackToCache(area, cleanSearch, cursor, callback);
                        }
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<List<DestinationDto>>> call, Throwable t) {
                        fallbackToCache(area, cleanSearch, cursor, callback);
                    }
                });
    }

    private void fallbackToCache(final String area, final String search, String cursor,
                                 final PageCallback callback) {
        if (cursor != null) {
            MAIN_HANDLER.post(callback::onError);
            return;
        }
        DB_EXECUTOR.execute(() -> {
            try {
                List<DestinationEntity> all = destinationDao.getCachedByArea(area);
                List<DestinationEntity> cached = new ArrayList<>();
                for (DestinationEntity item : all) {
                    if (VietnameseSearch.matches(search, item.getName(), item.getDistrict(),
                            item.getSummary(), item.getSlug())) {
                        cached.add(item);
                    }
                }
                if (cached.isEmpty()) {
                    MAIN_HANDLER.post(callback::onError);
                } else {
                    MAIN_HANDLER.post(() -> callback.onSuccess(cached, null, false, true));
                }
            } catch (RuntimeException exception) {
                MAIN_HANDLER.post(callback::onError);
            }
        });
    }

    public void loadDetail(String destinationId, final DetailCallback callback) {
        destinationApi.getDestinationDetail(destinationId)
                .enqueue(new Callback<ApiResponse<DestinationDetailDto>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<DestinationDetailDto>> call,
                                           Response<ApiResponse<DestinationDetailDto>> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                            callback.onSuccess(response.body().getData());
                        } else {
                            callback.onError(response.code() == 404);
                        }
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<DestinationDetailDto>> call, Throwable t) {
                        callback.onError(false);
                    }
                });
    }

    public void loadLandmarks(String destinationId, final LandmarksCallback callback) {
        destinationApi.getLandmarks(destinationId, null, 50)
                .enqueue(new Callback<ApiResponse<List<LandmarkDto>>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<List<LandmarkDto>>> call,
                                           Response<ApiResponse<List<LandmarkDto>>> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                            callback.onSuccess(response.body().getData());
                        } else {
                            callback.onError();
                        }
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<List<LandmarkDto>>> call, Throwable t) {
                        callback.onError();
                    }
                });
    }

    private static List<DestinationEntity> toEntities(List<DestinationDto> dtos) {
        List<DestinationEntity> entities = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (DestinationDto dto : dtos) {
            entities.add(new DestinationEntity(
                    dto.getId(),
                    dto.getSlug(),
                    dto.getName(),
                    dto.getArea(),
                    dto.getDistrict(),
                    dto.getSummary(),
                    dto.getCoverImageUrl(),
                    dto.getBestTime(),
                    dto.getEstimatedMinutes(),
                    dto.getLandmarkCount(),
                    dto.isFeatured(),
                    now
            ));
        }
        return entities;
    }

    private void notifySuccess(RefreshCallback callback) {
        if (callback != null) MAIN_HANDLER.post(callback::onSuccess);
    }

    private void notifyError(RefreshCallback callback) {
        if (callback != null) MAIN_HANDLER.post(callback::onError);
    }
}
