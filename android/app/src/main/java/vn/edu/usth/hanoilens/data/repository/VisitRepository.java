package vn.edu.usth.hanoilens.data.repository;

import android.content.Context;
import androidx.annotation.Nullable;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import vn.edu.usth.hanoilens.data.api.ApiClient;
import vn.edu.usth.hanoilens.data.api.DestinationApi;
import vn.edu.usth.hanoilens.data.api.HeritageApi;
import vn.edu.usth.hanoilens.data.api.VisitLifecycleApi;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.EndVisitResponseDto;
import vn.edu.usth.hanoilens.data.model.HeritageDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;

/**
 * Network access for the on-site visit (heritage explore page + visit map). Callbacks run on the main thread.
 * No position is ever sent: the live location of the visit map stays on the device.
 */
public class VisitRepository {

    public interface Result<T> {
        void onSuccess(@Nullable T value);

        /** @param code API error code (e.g. INVALID_VISIT_STATE) or NETWORK / UNKNOWN. */
        void onError(String code, String message);
    }

    private final VisitLifecycleApi visitApi;
    private final HeritageApi heritageApi;
    private final DestinationApi destinationApi;

    public VisitRepository(Context context) {
        this.visitApi = ApiClient.getClient(context).create(VisitLifecycleApi.class);
        this.heritageApi = ApiClient.getClient(context).create(HeritageApi.class);
        this.destinationApi = ApiClient.getClient(context).create(DestinationApi.class);
    }

    public void getActiveVisit(Result<VisitDto> result) {
        visitApi.getActiveVisit().enqueue(callback(result));
    }

    public void getVisit(String visitId, Result<VisitDetailDto> result) {
        visitApi.getVisit(visitId).enqueue(callback(result));
    }

    public void pause(String visitId, Result<VisitDto> result) {
        visitApi.pauseVisit(visitId, newKey()).enqueue(callback(result));
    }

    public void resume(String visitId, Result<VisitDto> result) {
        visitApi.resumeVisit(visitId, newKey()).enqueue(callback(result));
    }

    public void end(String visitId, @Nullable String note, Result<EndVisitResponseDto> result) {
        JsonObject body = new JsonObject();
        if (note != null && !note.isEmpty()) {
            body.addProperty("note", note);
        }
        visitApi.endVisit(visitId, body, newKey()).enqueue(callback(result));
    }

    public void getHeritage(String destinationId, Result<HeritageDto> result) {
        heritageApi.getHeritage(destinationId).enqueue(callback(result));
    }

    public void getLandmarks(String destinationId, final Result<List<LandmarkDto>> result) {
        destinationApi.getLandmarks(destinationId, null, 100).enqueue(new Callback<ApiResponse<List<LandmarkDto>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<LandmarkDto>>> call,
                                   Response<ApiResponse<List<LandmarkDto>>> response) {
                if (!response.isSuccessful() || response.body() == null) {
                    result.onError(errorCode(response), "HTTP " + response.code());
                    return;
                }
                List<LandmarkDto> landmarks = response.body().getData();
                result.onSuccess(landmarks == null ? new ArrayList<LandmarkDto>() : landmarks);
            }

            @Override
            public void onFailure(Call<ApiResponse<List<LandmarkDto>>> call, Throwable t) {
                result.onError("NETWORK", "network");
            }
        });
    }

    /** A fresh key per user action; a retry of the same action must reuse it (not needed for these one-tap calls). */
    private static String newKey() {
        return "android-" + UUID.randomUUID();
    }

    private <T> Callback<ApiResponse<T>> callback(final Result<T> result) {
        return new Callback<ApiResponse<T>>() {
            @Override
            public void onResponse(Call<ApiResponse<T>> call, Response<ApiResponse<T>> response) {
                if (response.isSuccessful() && response.body() != null) {
                    result.onSuccess(response.body().getData());
                } else {
                    result.onError(errorCode(response), "HTTP " + response.code());
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<T>> call, Throwable t) {
                result.onError("NETWORK", "network");
            }
        };
    }

    /** Reads {"error":{"code":...}} from the shared ErrorResponse envelope; never logs the body. */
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
        return "UNKNOWN";
    }
}
