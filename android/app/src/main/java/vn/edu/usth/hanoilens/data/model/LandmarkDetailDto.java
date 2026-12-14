package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;

/** Full landmark detail returned by {@code GET /v1/landmarks/{landmarkId}} ({@code components.schemas.Landmark}). */
public class LandmarkDetailDto {

    @SerializedName("id")
    private String id;

    @SerializedName("destinationId")
    private String destinationId;

    @SerializedName("name")
    private String name;

    @SerializedName("summary")
    private String summary;

    @SerializedName("description")
    private String description;

    @SerializedName("isCheckpoint")
    private boolean isCheckpoint;

    @SerializedName("imageUrl")
    private String imageUrl;

    @SerializedName("position")
    private GeoPointDto position;

    public String getId() {
        return id;
    }

    public String getDestinationId() {
        return destinationId;
    }

    public String getName() {
        return name;
    }

    @Nullable
    public String getSummary() {
        return summary;
    }

    @Nullable
    public String getDescription() {
        return description;
    }

    public boolean isCheckpoint() {
        return isCheckpoint;
    }

    @Nullable
    public String getImageUrl() {
        return imageUrl;
    }

    @Nullable
    public GeoPointDto getPosition() {
        return position;
    }
}
