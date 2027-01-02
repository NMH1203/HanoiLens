package vn.edu.usth.hanoilens.data.repository;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import vn.edu.usth.hanoilens.data.api.ApiClient;
import vn.edu.usth.hanoilens.data.api.JournalApi;
import vn.edu.usth.hanoilens.data.model.AlbumCreatedDto;
import vn.edu.usth.hanoilens.data.model.AlbumDto;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.RecapDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.model.VisitPhotoDto;

/** Network access for Travel Journal (P32), Visit detail (P33), and Albums/Recaps (P36-P38). */
public class JournalRepository {

    public interface Result<T> {
        void onSuccess(@Nullable T value);
        void onError(String code);
    }

    private final JournalApi api;

    public JournalRepository(@NonNull Context context) {
        this.api = ApiClient.getClient(context).create(JournalApi.class);
    }

    public void listVisits(Result<List<VisitDto>> result) {
        api.listVisits(30).enqueue(listCallback(result));
    }

    public void getVisit(String visitId, Result<VisitDetailDto> result) {
        api.getVisit(visitId).enqueue(singleCallback(result));
    }

    public void getVisitPhotos(String visitId, Result<List<VisitPhotoDto>> result) {
        api.getVisitPhotos(visitId, 50).enqueue(listCallback(result));
    }

    public void listAlbums(Result<List<AlbumDto>> result) {
        api.listAlbums(30).enqueue(listCallback(result));
    }

    public void getAlbum(String albumId, Result<AlbumDto> result) {
        api.getAlbum(albumId).enqueue(singleCallback(result));
    }

    public void createAlbum(String title, List<String> visitIds, List<String> photoIds,
                            String layout, String locationPrecision, Result<AlbumCreatedDto> result) {
        JsonObject body = new JsonObject();
        body.addProperty("title", title);
        JsonArray vArr = new JsonArray();
        for (String id : visitIds) vArr.add(id);
        body.add("visitIds", vArr);
        JsonArray pArr = new JsonArray();
        for (String id : photoIds) pArr.add(id);
        body.add("photoIds", pArr);
        body.addProperty("layout", layout);
        body.addProperty("locationPrecision", locationPrecision);
        api.createAlbum(body, newKey()).enqueue(singleCallback(result));
    }

    public void updateAlbumTitle(String albumId, String newTitle, Result<AlbumDto> result) {
        JsonObject body = new JsonObject();
        body.addProperty("title", newTitle);
        api.updateAlbum(albumId, body).enqueue(singleCallback(result));
    }

    public void deleteAlbum(String albumId, Result<Void> result) {
        api.deleteAlbum(albumId).enqueue(new Callback<Void>() {
            @Override
            public void onResponse(@NonNull Call<Void> call, @NonNull Response<Void> response) {
                if (response.isSuccessful()) {
                    result.onSuccess(null);
                } else {
                    result.onError(errorCode(response));
                }
            }

            @Override
            public void onFailure(@NonNull Call<Void> call, @NonNull Throwable t) {
                result.onError("NETWORK");
            }
        });
    }

    public void exportAlbum(String albumId, String format, Result<JsonObject> result) {
        JsonObject body = new JsonObject();
        body.addProperty("format", format);
        api.exportAlbum(albumId, body, newKey()).enqueue(singleCallback(result));
    }

    public void listRecaps(Result<List<RecapDto>> result) {
        api.listRecaps(20).enqueue(listCallback(result));
    }

    public void getRecap(String recapId, Result<RecapDto> result) {
        api.getRecap(recapId).enqueue(singleCallback(result));
    }

    private static String newKey() {
        return "android-" + UUID.randomUUID();
    }

    private <T> Callback<ApiResponse<T>> singleCallback(final Result<T> result) {
        return new Callback<ApiResponse<T>>() {
            @Override
            public void onResponse(@NonNull Call<ApiResponse<T>> call, @NonNull Response<ApiResponse<T>> response) {
                if (response.isSuccessful() && response.body() != null) {
                    result.onSuccess(response.body().getData());
                } else {
                    result.onError(errorCode(response));
                }
            }

            @Override
            public void onFailure(@NonNull Call<ApiResponse<T>> call, @NonNull Throwable t) {
                result.onError("NETWORK");
            }
        };
    }

    private <T> Callback<ApiResponse<List<T>>> listCallback(final Result<List<T>> result) {
        return new Callback<ApiResponse<List<T>>>() {
            @Override
            public void onResponse(@NonNull Call<ApiResponse<List<T>>> call,
                                   @NonNull Response<ApiResponse<List<T>>> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<T> data = response.body().getData();
                    result.onSuccess(data == null ? new ArrayList<>() : data);
                } else {
                    result.onError(errorCode(response));
                }
            }

            @Override
            public void onFailure(@NonNull Call<ApiResponse<List<T>>> call, @NonNull Throwable t) {
                result.onError("NETWORK");
            }
        };
    }

    private static String errorCode(Response<?> response) {
        if (response.code() == 404) return "NOT_FOUND";
        try {
            if (response.errorBody() != null) {
                JsonObject err = JsonParser.parseString(response.errorBody().string())
                        .getAsJsonObject().getAsJsonObject("error");
                if (err != null && err.has("code")) {
                    return err.get("code").getAsString();
                }
            }
        } catch (Exception ignored) {
            // fall through
        }
        return "UNKNOWN";
    }
}
