package vn.edu.usth.hanoilens.data.repository;

import android.content.Context;
import androidx.annotation.Nullable;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import vn.edu.usth.hanoilens.data.api.ApiClient;
import vn.edu.usth.hanoilens.data.api.DestinationApi;
import vn.edu.usth.hanoilens.data.api.JournalApi;
import vn.edu.usth.hanoilens.data.api.VisitLifecycleApi;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.DestinationStampsDto;
import vn.edu.usth.hanoilens.data.model.JournalAlbumDto;
import vn.edu.usth.hanoilens.data.model.JournalPhotoDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;

/** Network access for the Journal tab, trip detail, stamp collection and the "trip ended" page. Main-thread callbacks. */
public class JournalRepository {

    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String NETWORK = "NETWORK";

    public interface Result<T> {
        void onSuccess(T value);

        /** @param code API error code (e.g. NOT_FOUND), NETWORK or UNKNOWN. */
        void onError(String code);
    }

    /** One page of a cursor-paginated list. */
    public static class Page<T> {
        public final List<T> items;
        @Nullable public final String nextCursor;
        public final boolean hasMore;

        Page(List<T> items, @Nullable String nextCursor, boolean hasMore) {
            this.items = items;
            this.nextCursor = nextCursor;
            this.hasMore = hasMore;
        }
    }

    private final JournalApi journalApi;
    private final VisitLifecycleApi visitApi;
    private final DestinationApi destinationApi;

    public JournalRepository(Context context) {
        this.journalApi = ApiClient.getClient(context).create(JournalApi.class);
        this.visitApi = ApiClient.getClient(context).create(VisitLifecycleApi.class);
        this.destinationApi = ApiClient.getClient(context).create(DestinationApi.class);
    }

    public void getVisits(@Nullable String cursor, int limit, Result<Page<VisitDto>> result) {
        journalApi.getVisits(cursor, limit).enqueue(pageCallback(result));
    }

    public void getVisit(String visitId, Result<VisitDetailDto> result) {
        visitApi.getVisit(visitId).enqueue(valueCallback(result));
    }

    public void getPhotos(String visitId, Result<Page<JournalPhotoDto>> result) {
        journalApi.getVisitPhotos(visitId, null, 50).enqueue(pageCallback(result));
    }

    public void getAlbums(Result<Page<JournalAlbumDto>> result) {
        journalApi.getAlbums(null, 20).enqueue(pageCallback(result));
    }

    public void getStamps(Result<List<DestinationStampsDto>> result) {
        journalApi.getStamps().enqueue(valueCallback(result));
    }

    public void getLandmarks(String destinationId, Result<List<LandmarkDto>> result) {
        destinationApi.getLandmarks(destinationId, null, 100).enqueue(valueCallback(result));
    }

    // ---- plumbing ---------------------------------------------------------------------------------

    private <T> Callback<ApiResponse<List<T>>> pageCallback(final Result<Page<T>> result) {
        return new Callback<ApiResponse<List<T>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<T>>> call, Response<ApiResponse<List<T>>> response) {
                ApiResponse<List<T>> body = response.body();
                if (!response.isSuccessful() || body == null) {
                    result.onError(errorCode(response));
                    return;
                }
                List<T> items = body.getData() == null ? new ArrayList<T>() : body.getData();
                boolean hasMore = body.getPagination() != null && body.getPagination().hasMore();
                String next = body.getPagination() == null ? null : body.getPagination().getNextCursor();
                result.onSuccess(new Page<>(items, next, hasMore));
            }

            @Override
            public void onFailure(Call<ApiResponse<List<T>>> call, Throwable t) {
                result.onError(NETWORK);
            }
        };
    }

    private <T> Callback<ApiResponse<T>> valueCallback(final Result<T> result) {
        return new Callback<ApiResponse<T>>() {
            @Override
            public void onResponse(Call<ApiResponse<T>> call, Response<ApiResponse<T>> response) {
                ApiResponse<T> body = response.body();
                if (!response.isSuccessful() || body == null || body.getData() == null) {
                    result.onError(errorCode(response));
                    return;
                }
                result.onSuccess(body.getData());
            }

            @Override
            public void onFailure(Call<ApiResponse<T>> call, Throwable t) {
                result.onError(NETWORK);
            }
        };
    }

    /** Reads {"error":{"code":...}}; never logs the body. */
    private static String errorCode(Response<?> response) {
        try {
            if (response.errorBody() != null) {
                JsonObject error = JsonParser.parseString(response.errorBody().string())
                        .getAsJsonObject().getAsJsonObject("error");
                if (error != null && error.has("code")) {
                    return error.get("code").getAsString();
                }
            }
        } catch (Exception ignored) {
            // fall through
        }
        return response.code() == 404 ? NOT_FOUND : "UNKNOWN";
    }
}
