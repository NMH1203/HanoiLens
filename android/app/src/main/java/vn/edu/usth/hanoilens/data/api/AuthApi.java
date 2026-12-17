package vn.edu.usth.hanoilens.data.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.AuthResponseDto;
import vn.edu.usth.hanoilens.data.model.LoginRequest;
import vn.edu.usth.hanoilens.data.model.RefreshTokenRequest;
import vn.edu.usth.hanoilens.data.model.RegisterRequest;
import vn.edu.usth.hanoilens.data.model.UpdateProfileRequestDto;
import vn.edu.usth.hanoilens.data.model.UserProfileDto;

public interface AuthApi {

    @POST("auth/register")
    Call<ApiResponse<JsonObject>> register(@Body RegisterRequest request);

    @POST("auth/register")
    Call<ApiResponse<UserProfileDto>> registerUser(@Body RegisterRequest request);

    @POST("auth/login")
    Call<ApiResponse<AuthResponseDto>> login(@Body LoginRequest request);

    @POST("auth/refresh")
    Call<ApiResponse<AuthResponseDto>> refresh(@Body RefreshTokenRequest request);

    @POST("auth/logout")
    Call<ApiResponse<Void>> logout();

    @POST("auth/logout")
    Call<Void> logoutSession(@Body RefreshTokenRequest request);

    @GET("me")
    Call<ApiResponse<JsonObject>> getCurrentProfile();

    @GET("me")
    Call<ApiResponse<UserProfileDto>> getProfile();

    @PATCH("me")
    Call<ApiResponse<JsonObject>> updateCurrentProfile(@Body JsonObject patch);

    @PATCH("me")
    Call<ApiResponse<UserProfileDto>> updateProfile(@Body UpdateProfileRequestDto patch);

    @GET("me/stamps")
    Call<ApiResponse<JsonArray>> getMyStamps();
}
