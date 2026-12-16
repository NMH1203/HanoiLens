package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;
import java.util.Collections;
import java.util.List;

/** Error envelope of the backend: {@code {"error":{"code":"...","message":"...","details":[...],"requestId":"..."}}}. */
public class ApiErrorResponse {

    @SerializedName("error")
    private Body error;

    public String getCode() {
        return error == null ? null : error.code;
    }

    public String getMessage() {
        return error == null ? null : error.message;
    }

    public String getRequestId() {
        return error == null ? null : error.requestId;
    }

    public List<FieldDetail> getDetails() {
        return error == null || error.details == null ? Collections.emptyList() : error.details;
    }

    public static class Body {
        @SerializedName("code")
        private String code;

        @SerializedName("message")
        private String message;

        @SerializedName("requestId")
        private String requestId;

        @SerializedName("details")
        private List<FieldDetail> details;
    }

    public static class FieldDetail {
        @SerializedName("field")
        private String field;

        @SerializedName("reason")
        private String reason;

        public String getField() {
            return field;
        }

        public String getReason() {
            return reason;
        }
    }
}
