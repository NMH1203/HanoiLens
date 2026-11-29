package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

public class AuthResponseDto {
    @SerializedName("accessToken")
    private String accessToken;

    @SerializedName("refreshToken")
    private String refreshToken;

    @SerializedName("expiresAt")
    private String expiresAt;

    @SerializedName("tokenType")
    private String tokenType;

    @SerializedName("expiresIn")
    private long expiresIn;

    public String getAccessToken() {
        return accessToken;
    }

    public String getRefreshToken() {
        return refreshToken;
    }

    public String getExpiresAt() {
        return expiresAt;
    }

    public String getTokenType() {
        return tokenType;
    }

    public long getExpiresIn() {
        return expiresIn;
    }
}
