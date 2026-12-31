package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;

/** openapi CollectedStamp: one stamp of the catalogue and whether THIS user has collected it. */
public class CollectedStampDto {
    @SerializedName("id") private String id;
    @SerializedName("landmarkId") private String landmarkId;
    @SerializedName("collected") private boolean collected;
    @SerializedName("collectedAt") private String collectedAt;
    @SerializedName("artworkUrl") private String artworkUrl;

    public String getId() { return id; }
    /** Null for a heritage stamp. */
    @Nullable public String getLandmarkId() { return landmarkId; }
    public boolean isCollected() { return collected; }
    @Nullable public String getCollectedAt() { return collectedAt; }
    @Nullable public String getArtworkUrl() { return artworkUrl; }
}
