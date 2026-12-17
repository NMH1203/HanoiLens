package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;

/** Response payload of {@code PUT /v1/visits/{visitId}/landmarks/{landmarkId}}. */
public class UnlockLandmarkResponseDto {

    @SerializedName("landmark")
    private LandmarkDetailDto landmark;

    @SerializedName("stampCollected")
    private StampCollectedDto stampCollected;

    @Nullable
    public LandmarkDetailDto getLandmark() {
        return landmark;
    }

    @Nullable
    public StampCollectedDto getStampCollected() {
        return stampCollected;
    }

    public static class StampCollectedDto {
        @SerializedName("id")
        private String id;

        @SerializedName("name")
        private String name;

        @SerializedName("artworkUrl")
        private String artworkUrl;

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        @Nullable
        public String getArtworkUrl() {
            return artworkUrl;
        }
    }
}
