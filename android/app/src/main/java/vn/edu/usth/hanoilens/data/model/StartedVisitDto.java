package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Response of {@code POST /visits}: the visit plus {@code stampCollected} (null if the user already had the stamp). */
public class StartedVisitDto {

    @SerializedName("id")
    private String id;

    @SerializedName("destination")
    private NamedRefDto destination;

    @SerializedName("status")
    private String status;

    @SerializedName("landmarkCount")
    private int landmarkCount;

    @SerializedName("stampCollected")
    private StampRefDto stampCollected;

    public String getId() {
        return id;
    }

    public NamedRefDto getDestination() {
        return destination;
    }

    public String getStatus() {
        return status;
    }

    public int getLandmarkCount() {
        return landmarkCount;
    }

    public StampRefDto getStampCollected() {
        return stampCollected;
    }
}
