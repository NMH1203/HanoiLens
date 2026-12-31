package vn.edu.usth.hanoilens.data.api;

import com.google.gson.JsonObject;
import java.util.List;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;
import vn.edu.usth.hanoilens.data.model.AlbumCreatedDto;
import vn.edu.usth.hanoilens.data.model.AlbumDto;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.RecapDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.model.VisitPhotoDto;

/** Typed Retrofit endpoints for Journal (P32/P33) and Albums/Recaps (P36/P37/P38). */
public interface JournalApi {

    @GET("visits")
    Call<ApiResponse<List<VisitDto>>> listVisits(@Query("limit") Integer limit);

    @GET("visits/{visitId}")
    Call<ApiResponse<VisitDetailDto>> getVisit(@Path("visitId") String visitId);

    @GET("visits/{visitId}/photos")
    Call<ApiResponse<List<VisitPhotoDto>>> getVisitPhotos(
            @Path("visitId") String visitId,
            @Query("limit") Integer limit
    );

    @GET("albums")
    Call<ApiResponse<List<AlbumDto>>> listAlbums(@Query("limit") Integer limit);

    @POST("albums")
    Call<ApiResponse<AlbumCreatedDto>> createAlbum(
            @Body JsonObject request,
            @Header("Idempotency-Key") String idempotencyKey
    );

    @GET("albums/{albumId}")
    Call<ApiResponse<AlbumDto>> getAlbum(@Path("albumId") String albumId);

    @PATCH("albums/{albumId}")
    Call<ApiResponse<AlbumDto>> updateAlbum(
            @Path("albumId") String albumId,
            @Body JsonObject request
    );

    @DELETE("albums/{albumId}")
    Call<Void> deleteAlbum(@Path("albumId") String albumId);

    @POST("albums/{albumId}/exports")
    Call<ApiResponse<JsonObject>> exportAlbum(
            @Path("albumId") String albumId,
            @Body JsonObject request,
            @Header("Idempotency-Key") String idempotencyKey
    );

    @GET("recaps")
    Call<ApiResponse<List<RecapDto>>> listRecaps(@Query("limit") Integer limit);

    @GET("recaps/{recapId}")
    Call<ApiResponse<RecapDto>> getRecap(@Path("recapId") String recapId);

    @POST("recaps/{recapId}/regenerate")
    Call<ApiResponse<RecapDto>> regenerateRecap(
            @Path("recapId") String recapId,
            @Header("Idempotency-Key") String idempotencyKey
    );
}
