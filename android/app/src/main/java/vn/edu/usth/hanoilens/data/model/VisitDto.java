package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** openapi.yaml schema Visit. Status is ACTIVE | PAUSED | ENDED (there is no cancelled state, ADR 011). */
public class VisitDto {
    public static final String ACTIVE = "ACTIVE";
    public static final String PAUSED = "PAUSED";
    public static final String ENDED = "ENDED";

    @SerializedName("id") private String id;
    @SerializedName("destination") private NamedRefDto destination;
    @SerializedName("status") private String status;
    @SerializedName("startedAt") private String startedAt;
    @SerializedName("pausedAt") private String pausedAt;
    @SerializedName("endedAt") private String endedAt;
    @SerializedName("unlockedLandmarkCount") private int unlockedLandmarkCount;
    @SerializedName("landmarkCount") private int landmarkCount;
    @SerializedName("photoCount") private int photoCount;
    @SerializedName("locationPrecision") private String locationPrecision;

    public String getId() { return id; }
    public NamedRefDto getDestination() { return destination; }
    public String getStatus() { return status; }
    public String getStartedAt() { return startedAt; }
    public String getPausedAt() { return pausedAt; }
    public String getEndedAt() { return endedAt; }
    public int getUnlockedLandmarkCount() { return unlockedLandmarkCount; }
    public int getLandmarkCount() { return landmarkCount; }
    public int getPhotoCount() { return photoCount; }
    public String getLocationPrecision() { return locationPrecision; }

    public boolean isOpenForDestination(String destinationId) {
        return id != null && destinationId != null && destination != null
                && destinationId.equals(destination.getId())
                && (ACTIVE.equals(status) || PAUSED.equals(status));
    }
}
