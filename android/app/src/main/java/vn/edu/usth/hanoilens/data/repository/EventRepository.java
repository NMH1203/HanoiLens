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
import vn.edu.usth.hanoilens.data.api.EventApi;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.EventDto;

/** Network access for the public event feed. Callbacks run on the main thread. */
public class EventRepository {

    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String NETWORK = "NETWORK";

    public interface Result<T> {
        void onSuccess(T value);

        /** @param code API error code (e.g. NOT_FOUND) or NETWORK / UNKNOWN. */
        void onError(String code);
    }

    public static class Page {
        public final List<EventDto> items;
        @Nullable public final String nextCursor;
        public final boolean hasMore;

        Page(List<EventDto> items, @Nullable String nextCursor, boolean hasMore) {
            this.items = items;
            this.nextCursor = nextCursor;
            this.hasMore = hasMore;
        }
    }

    private final EventApi api;

    public EventRepository(Context context) {
        this.api = ApiClient.getClient(context).create(EventApi.class);
    }

    /** One page of upcoming and ongoing events (server default window: the next 30 days). */
    public void getEvents(@Nullable String cursor, int limit, final Result<Page> result) {
        getEvents(cursor, limit, null, result);
    }

    /** Searches upcoming and ongoing events by title, venue, or description (diacritic-insensitive). */
    public void searchEvents(@Nullable String search, int limit, final Result<Page> result) {
        getEvents(null, limit, search, result);
    }

    private void getEvents(@Nullable String cursor, int limit, @Nullable String search, final Result<Page> result) {
        api.getEvents(cursor, limit, null, null, null, null, null, search)
                .enqueue(new Callback<ApiResponse<List<EventDto>>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<List<EventDto>>> call,
                                           Response<ApiResponse<List<EventDto>>> response) {
                        ApiResponse<List<EventDto>> body = response.body();
                        if (!response.isSuccessful() || body == null) {
                            result.onError(errorCode(response));
                            return;
                        }
                        List<EventDto> items = body.getData() == null ? new ArrayList<>() : body.getData();
                        boolean hasMore = body.getPagination() != null && body.getPagination().hasMore();
                        String next = body.getPagination() == null ? null : body.getPagination().getNextCursor();
                        result.onSuccess(new Page(items, next, hasMore));
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<List<EventDto>>> call, Throwable t) {
                        result.onError(NETWORK);
                    }
                });
    }

    public void getEvent(String eventId, final Result<EventDto> result) {
        api.getEvent(eventId).enqueue(new Callback<ApiResponse<EventDto>>() {
            @Override
            public void onResponse(Call<ApiResponse<EventDto>> call, Response<ApiResponse<EventDto>> response) {
                ApiResponse<EventDto> body = response.body();
                if (!response.isSuccessful() || body == null || body.getData() == null) {
                    result.onError(errorCode(response));
                    return;
                }
                result.onSuccess(body.getData());
            }

            @Override
            public void onFailure(Call<ApiResponse<EventDto>> call, Throwable t) {
                result.onError(NETWORK);
            }
        });
    }

    /** Reads {"error":{"code":...}} from the shared error envelope; never logs the body. */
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
