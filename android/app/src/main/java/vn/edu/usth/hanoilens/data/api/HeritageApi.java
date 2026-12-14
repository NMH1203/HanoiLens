package vn.edu.usth.hanoilens.data.api;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Path;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.HeritageDto;

/** GET /destinations/{id} with the geofence the visit map draws (DestinationApi keeps the list-card shape). */
public interface HeritageApi {

    @GET("destinations/{destinationId}")
    Call<ApiResponse<HeritageDto>> getHeritage(@Path("destinationId") String destinationId);
}
