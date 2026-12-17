package vn.edu.usth.hanoilens.data.api;

import java.util.List;
import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Path;
import retrofit2.http.Query;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.EventDto;

/** docs/API.md §6. Events are public: no login needed, only published events are returned. */
public interface EventApi {

    /** {@code status} filters the time phase: ONGOING | UPCOMING | ENDED. Without from/to the server uses the next 30 days. */
    @GET("events")
    Call<ApiResponse<List<EventDto>>> getEvents(
            @Query("cursor") String cursor,
            @Query("limit") Integer limit,
            @Query("from") String from,
            @Query("to") String to,
            @Query("status") String status,
            @Query("district") String district,
            @Query("destinationId") String destinationId,
            @Query("search") String search
    );

    /** The point is sent for this query only and is never stored (docs/API.md §6). */
    @GET("events/nearby")
    Call<ApiResponse<List<EventDto>>> getNearbyEvents(
            @Query("latitude") double latitude,
            @Query("longitude") double longitude,
            @Query("radiusMeters") Integer radiusMeters,
            @Query("from") String from,
            @Query("to") String to,
            @Query("cursor") String cursor,
            @Query("limit") Integer limit
    );

    @GET("events/{eventId}")
    Call<ApiResponse<EventDto>> getEvent(@Path("eventId") String eventId);
}
