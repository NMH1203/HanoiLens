package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Landmark summary of {@code GET /destinations/{id}/landmarks}. */
public class LandmarkDto {

    @SerializedName("id")
    private String id;

    @SerializedName("destinationId")
    private String destinationId;

    @SerializedName("name")
    private String name;

    @SerializedName("description")
    private String description;

    @SerializedName("isCheckpoint")
    private boolean isCheckpoint;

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

    public String getDescription() {
        return description;
    }

    public boolean isCheckpoint() {
        return isCheckpoint;
    }

    public GeoPointDto getPosition() {
        return position;
    }
}
