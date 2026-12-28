package vn.edu.usth.hanoilens.data.api;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.PUT;
import retrofit2.http.Path;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.LandmarkDetailDto;
import vn.edu.usth.hanoilens.data.model.QaAnswerDto;
import vn.edu.usth.hanoilens.data.model.QaRequestDto;
import vn.edu.usth.hanoilens.data.model.RecognitionResultDto;
import vn.edu.usth.hanoilens.data.model.RecognitionUnlockResultDto;
import vn.edu.usth.hanoilens.data.model.RecognizeAndUnlockHeritageRequestDto;
import vn.edu.usth.hanoilens.data.model.RecognizeLandmarkRequestDto;
import vn.edu.usth.hanoilens.data.model.UnlockLandmarkRequestDto;
import vn.edu.usth.hanoilens.data.model.UnlockLandmarkResponseDto;

/**
 * Retrofit endpoints for landmark classification, visit landmark unlocking, landmark cultural
 * details, and historical RAG Q&amp;A (T37).
 */
public interface AiApi {

    @POST("ai/recognize-landmark")
    Call<ApiResponse<RecognitionResultDto>> recognizeLandmark(
            @Body RecognizeLandmarkRequestDto request);

    @POST("ai/recognize-and-unlock-heritage")
    Call<ApiResponse<RecognitionUnlockResultDto>> recognizeAndUnlockHeritage(
            @Body RecognizeAndUnlockHeritageRequestDto request);

    @POST("ai/qa")
    Call<ApiResponse<QaAnswerDto>> askHistoricalQuestion(@Body QaRequestDto request);

    @GET("landmarks/{landmarkId}")
    Call<ApiResponse<LandmarkDetailDto>> getLandmarkDetail(@Path("landmarkId") String landmarkId);

    @PUT("visits/{visitId}/landmarks/{landmarkId}")
    Call<ApiResponse<UnlockLandmarkResponseDto>> unlockVisitLandmark(
            @Path("visitId") String visitId,
            @Path("landmarkId") String landmarkId,
            @Body UnlockLandmarkRequestDto request);
}
