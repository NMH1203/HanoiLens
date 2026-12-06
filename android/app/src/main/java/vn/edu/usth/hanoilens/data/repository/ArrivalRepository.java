package vn.edu.usth.hanoilens.data.repository;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import vn.edu.usth.hanoilens.data.api.ApiClient;
import vn.edu.usth.hanoilens.data.api.DestinationApi;
import vn.edu.usth.hanoilens.data.api.VisitApi;
import vn.edu.usth.hanoilens.data.model.ApiErrorResponse;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.ArrivalCheckDto;
import vn.edu.usth.hanoilens.data.model.StartedVisitDto;

/**
 * "Tới nơi → mở khóa" (UI_DESIGN P17): {@code POST /destinations/{id}/arrival-checks}, then {@code POST /visits}.
 *
 * Privacy: the position only travels as arguments into {@link #checkArrival}; it is copied into the request body
 * and never stored, cached or logged (ApiClient also never logs bodies).
 */
public class ArrivalRepository {

    /** Why a call failed. {@link #code} is the backend error code when there was one (e.g. ACTIVE_VISIT_EXISTS). */
    public static final class Failure {
        public final int httpStatus;
        @Nullable
        public final String code;
        public final boolean network;

        Failure(int httpStatus, @Nullable String code, boolean network) {
            this.httpStatus = httpStatus;
            this.code = code;
            this.network = network;
        }
    }

    public interface ArrivalCallback {
        void onResult(@NonNull ArrivalCheckDto check);

        void onFailure(@NonNull Failure failure);
    }

    public interface VisitCallback {
        void onStarted(@NonNull StartedVisitDto visit);

        void onFailure(@NonNull Failure failure);
    }

    private static final Gson GSON = new Gson();

    private final DestinationApi destinationApi;
    private final VisitApi visitApi;

    public ArrivalRepository(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        this.destinationApi = ApiClient.getClient(appContext).create(DestinationApi.class);
        this.visitApi = ApiClient.getClient(appContext).create(VisitApi.class);
    }

    public void checkArrival(@NonNull String destinationId, double latitude, double longitude,
                             float accuracyMeters, long observedAtMillis, @NonNull ArrivalCallback callback) {
        JsonObject position = new JsonObject();
        position.addProperty("latitude", latitude);
        position.addProperty("longitude", longitude);
        JsonObject body = new JsonObject();
        body.add("position", position);
        body.addProperty("accuracyMeters", accuracyMeters);
        body.addProperty("observedAt", Instant.ofEpochMilli(observedAtMillis).toString());

        destinationApi.checkArrival(destinationId, body).enqueue(new Callback<ApiResponse<ArrivalCheckDto>>() {
            @Override
            public void onResponse(Call<ApiResponse<ArrivalCheckDto>> call, Response<ApiResponse<ArrivalCheckDto>> response) {
                if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                    callback.onResult(response.body().getData());
                } else {
                    callback.onFailure(failureOf(response));
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<ArrivalCheckDto>> call, Throwable t) {
                callback.onFailure(new Failure(0, null, true));
            }
        });
    }

    /** {@code idempotencyKey}: reuse the same key when retrying the same arrival check. */
    public void startVisit(@NonNull String destinationId, @NonNull String arrivalCheckId,
                           @NonNull String idempotencyKey, @NonNull VisitCallback callback) {
        JsonObject body = new JsonObject();
        body.addProperty("destinationId", destinationId);
        body.addProperty("arrivalCheckId", arrivalCheckId);
        body.addProperty("locationPrecision", "DESTINATION");

        visitApi.createVisit(body, idempotencyKey).enqueue(new Callback<ApiResponse<StartedVisitDto>>() {
            @Override
            public void onResponse(Call<ApiResponse<StartedVisitDto>> call, Response<ApiResponse<StartedVisitDto>> response) {
                if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                    callback.onStarted(response.body().getData());
                } else {
                    callback.onFailure(failureOf(response));
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<StartedVisitDto>> call, Throwable t) {
                callback.onFailure(new Failure(0, null, true));
            }
        });
    }

    @NonNull
    public static String newIdempotencyKey() {
        return UUID.randomUUID().toString();
    }

    private static Failure failureOf(Response<?> response) {
        String code = null;
        ResponseBody errorBody = response.errorBody();
        if (errorBody != null) {
            try {
                ApiErrorResponse parsed = GSON.fromJson(errorBody.string(), ApiErrorResponse.class);
                code = parsed == null ? null : parsed.getCode();
            } catch (IOException | RuntimeException ignored) {
                // Unreadable error body: the HTTP status alone decides what happens next.
            }
        }
        return new Failure(response.code(), code, false);
    }
}
