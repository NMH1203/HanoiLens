package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;

/**
 * OpenAPI {@code PhotoVariant} schema returned inside {@code GET /v1/photos/{photoId}}.
 * The {@code url} field is a short-lived signed GET URL and must never be logged.
 */
public class PhotoVariantDto {

    public static final String KIND_THUMBNAIL = "THUMBNAIL";
    public static final String KIND_PREVIEW = "PREVIEW";
    public static final String KIND_EDIT = "EDIT";

    @SerializedName("id")
    private String id;

    @SerializedName("kind")
    private String kind;

    @SerializedName("status")
    private String status;

    @SerializedName("url")
    private String url;

    public PhotoVariantDto() {
    }

    public PhotoVariantDto(
            @Nullable String id,
            @Nullable String kind,
            @Nullable String status,
            @Nullable String url) {
        this.id = id;
        this.kind = kind;
        this.status = status;
        this.url = url;
    }

    @Nullable
    public String getId() {
        return id;
    }

    @Nullable
    public String getKind() {
        return kind;
    }

    @Nullable
    public String getStatus() {
        return status;
    }

    @Nullable
    public String getUrl() {
        return url;
    }
}
