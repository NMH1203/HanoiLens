package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Error envelope of the backend: {@code {"error":{"code":"...","message":"..."}}}. */
public class ApiErrorResponse {

    @SerializedName("error")
    private Body error;

    public String getCode() {
        return error == null ? null : error.code;
    }

    public static class Body {
        @SerializedName("code")
        private String code;

        @SerializedName("message")
        private String message;
    }
}
