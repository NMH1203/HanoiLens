package vn.edu.usth.hanoilens.data.api;

import java.util.List;
import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Path;
import retrofit2.http.Query;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.DestinationStampsDto;
import vn.edu.usth.hanoilens.data.model.JournalAlbumDto;
import vn.edu.usth.hanoilens.data.model.JournalPhotoDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;

/** Read-only endpoints behind the Journal tab (docs/API.md §7-9). Everything is scoped to the signed-in user. */
public interface JournalApi {

    /** The user's visits, newest first (P32). */
    @GET("visits")
    Call<ApiResponse<List<VisitDto>>> getVisits(
            @Query("cursor") String cursor,
            @Query("limit") Integer limit
    );

    @GET("visits/{visitId}/photos")
    Call<ApiResponse<List<JournalPhotoDto>>> getVisitPhotos(
            @Path("visitId") String visitId,
            @Query("cursor") String cursor,
            @Query("limit") Integer limit
    );

    @GET("albums")
    Call<ApiResponse<List<JournalAlbumDto>>> getAlbums(
            @Query("cursor") String cursor,
            @Query("limit") Integer limit
    );

    /** The caller's stamp collection (P15, P28). */
    @GET("me/stamps")
    Call<ApiResponse<List<DestinationStampsDto>>> getStamps();
}
