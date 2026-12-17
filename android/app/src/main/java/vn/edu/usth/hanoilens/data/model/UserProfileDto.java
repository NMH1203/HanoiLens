package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Typed representation of {@code components.schemas.User} in {@code openapi.yaml}. */
public class UserProfileDto {

    @SerializedName("id")
    private String id;

    @SerializedName("displayName")
    private String displayName;

    @SerializedName("email")
    private String email;

    @SerializedName("locale")
    private String locale;

    @SerializedName("defaultLocationPrecision")
    private String defaultLocationPrecision;

    @SerializedName("autoJourneyAlbum")
    private boolean autoJourneyAlbum = true;

    @SerializedName("createdAt")
    private String createdAt;

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getEmail() {
        return email;
    }

    public String getLocale() {
        return locale;
    }

    public String getDefaultLocationPrecision() {
        return defaultLocationPrecision;
    }

    public boolean isAutoJourneyAlbum() {
        return autoJourneyAlbum;
    }

    public String getCreatedAt() {
        return createdAt;
    }
}
