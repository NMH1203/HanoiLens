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
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.PhotoEditRequest;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.PhotoExportRequest;

public interface MediaApi {

    @POST("media/uploads")
    Call<ApiResponse<JsonObject>> createUpload(
            @Body JsonObject request,
            @Header("Idempotency-Key") String idempotencyKey
    );

    @POST("media/uploads/{uploadId}/complete")
    Call<ApiResponse<JsonObject>> completeUpload(
            @Path("uploadId") String uploadId,
            @Body JsonObject request,
            @Header("Idempotency-Key") String idempotencyKey
    );

    @GET("photos/{photoId}")
    Call<ApiResponse<JsonObject>> getPhoto(@Path("photoId") String photoId);

    @PATCH("photos/{photoId}")
    Call<ApiResponse<JsonObject>> patchPhoto(
            @Path("photoId") String photoId,
            @Body JsonObject request
    );

    @DELETE("photos/{photoId}")
    Call<Void> deletePhoto(@Path("photoId") String photoId);

    @POST("photos/{photoId}/edits")
    Call<ApiResponse<JsonObject>> createPhotoEdit(
            @Path("photoId") String photoId,
            @Body PhotoEditRequest request,
            @Header("Idempotency-Key") String idempotencyKey
    );

    @POST("photos/{photoId}/exports")
    Call<ApiResponse<JsonObject>> createPhotoExport(
            @Path("photoId") String photoId,
            @Body PhotoExportRequest request,
            @Header("Idempotency-Key") String idempotencyKey
    );

    @GET("exports/{exportId}")
    Call<ApiResponse<JsonObject>> getExport(@Path("exportId") String exportId);

    @GET("stickers")
    Call<ApiResponse<List<JsonObject>>> getStickers();

    @GET("edit-presets")
    Call<ApiResponse<JsonObject>> getEditPresets();

    @GET("visits/{visitId}/photos")
    Call<ApiResponse<List<JsonObject>>> getVisitPhotos(
            @Path("visitId") String visitId,
            @Query("cursor") String cursor,
            @Query("limit") Integer limit
    );

    @GET("albums")
    Call<ApiResponse<List<JsonObject>>> getAlbums(
            @Query("cursor") String cursor,
            @Query("limit") Integer limit,
            @Query("destinationId") String destinationId
    );

    @GET("albums/{albumId}")
    Call<ApiResponse<JsonObject>> getAlbum(@Path("albumId") String albumId);

    @GET("recaps")
    Call<ApiResponse<List<JsonObject>>> getRecaps(
            @Query("cursor") String cursor,
            @Query("limit") Integer limit,
            @Query("type") String type,
            @Query("status") String status
    );

    @GET("recaps/{recapId}")
    Call<ApiResponse<JsonObject>> getRecap(@Path("recapId") String recapId);
}
