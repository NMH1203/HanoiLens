package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;

/** Allowlisted PATCH body for {@code PATCH /v1/me}. Null fields are omitted by Gson. */
public class UpdateProfileRequestDto {

    @SerializedName("displayName")
    private final String displayName;

    @SerializedName("locale")
    private final String locale;

    @SerializedName("defaultLocationPrecision")
    private final String defaultLocationPrecision;

    @SerializedName("autoJourneyAlbum")
    private final Boolean autoJourneyAlbum;

    public UpdateProfileRequestDto(
            @Nullable String displayName,
            @Nullable String locale,
            @Nullable String defaultLocationPrecision,
            @Nullable Boolean autoJourneyAlbum) {
        this.displayName = displayName;
        this.locale = locale;
        this.defaultLocationPrecision = defaultLocationPrecision;
        this.autoJourneyAlbum = autoJourneyAlbum;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getLocale() {
        return locale;
    }

    public String getDefaultLocationPrecision() {
        return defaultLocationPrecision;
    }

    public Boolean getAutoJourneyAlbum() {
        return autoJourneyAlbum;
    }
}
