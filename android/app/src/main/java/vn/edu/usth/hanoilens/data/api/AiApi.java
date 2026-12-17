package vn.edu.usth.hanoilens.data.api;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.POST;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.QaAnswerDto;
import vn.edu.usth.hanoilens.data.model.QaRequest;

public interface AiApi {

    /** Historical RAG question (Model 2). 503 means the AI runtime is down; static content stays usable. */
    @POST("ai/qa")
    Call<ApiResponse<QaAnswerDto>> askQuestion(@Body QaRequest request);
}
