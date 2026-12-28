package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;

/**
 * Request body for {@code POST /v1/ai/recognize-and-unlock-heritage}.
 * Coordinates are optional, evaluated in memory on the backend, and never stored or sent to AI runtime.
 */
public class RecognizeAndUnlockHeritageRequestDto {

    @SerializedName("imageBase64")
    private final String imageBase64;

    @SerializedName("latitude")
    @Nullable
    private final Double latitude;

    @SerializedName("longitude")
    @Nullable
    private final Double longitude;

    @SerializedName("locationPrecision")
    @Nullable
    private final String locationPrecision;

    public RecognizeAndUnlockHeritageRequestDto(
            @NonNull String imageBase64,
            @Nullable Double latitude,
            @Nullable Double longitude,
            @Nullable String locationPrecision) {
        this.imageBase64 = imageBase64;
        this.latitude = latitude;
        this.longitude = longitude;
        this.locationPrecision = locationPrecision;
    }

    public String getImageBase64() {
        return imageBase64;
    }

    @Nullable
    public Double getLatitude() {
        return latitude;
    }

    @Nullable
    public Double getLongitude() {
        return longitude;
    }

    @Nullable
    public String getLocationPrecision() {
        return locationPrecision;
    }
}
