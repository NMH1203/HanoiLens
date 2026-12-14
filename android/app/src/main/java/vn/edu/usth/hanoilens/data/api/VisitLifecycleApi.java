package vn.edu.usth.hanoilens.data.api;

import com.google.gson.JsonObject;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.POST;
import retrofit2.http.Path;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.EndVisitResponseDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;

/**
 * Typed view of the visit lifecycle endpoints used by the heritage explore page (docs/API.md §7).
 * There is no cancel endpoint (ADR 011). Creating a visit stays in {@link VisitApi} (arrival flow).
 */
public interface VisitLifecycleApi {

    /** {@code data} is null when the user has no ACTIVE or PAUSED visit. */
    @GET("visits/active")
    Call<ApiResponse<VisitDto>> getActiveVisit();

    @GET("visits/{visitId}")
    Call<ApiResponse<VisitDetailDto>> getVisit(@Path("visitId") String visitId);

    @POST("visits/{visitId}/pause")
    Call<ApiResponse<VisitDto>> pauseVisit(
            @Path("visitId") String visitId,
            @Header("Idempotency-Key") String idempotencyKey
    );

    @POST("visits/{visitId}/resume")
    Call<ApiResponse<VisitDto>> resumeVisit(
            @Path("visitId") String visitId,
            @Header("Idempotency-Key") String idempotencyKey
    );

    @POST("visits/{visitId}/end")
    Call<ApiResponse<EndVisitResponseDto>> endVisit(
            @Path("visitId") String visitId,
            @Body JsonObject request,
            @Header("Idempotency-Key") String idempotencyKey
    );
}
