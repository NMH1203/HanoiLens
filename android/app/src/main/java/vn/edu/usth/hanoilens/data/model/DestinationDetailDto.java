package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Response of {@code GET /destinations/{id}} (docs/API.md §5). Only the fields the preview screen needs. */
public class DestinationDetailDto {

    @SerializedName("id")
    private String id;

    @SerializedName("slug")
    private String slug;

    @SerializedName("name")
    private String name;

    @SerializedName("area")
    private String area;

    @SerializedName("district")
    private String district;

    @SerializedName("summary")
    private String summary;

    @SerializedName("description")
    private String description;

    @SerializedName("architecture")
    private String architecture;

    @SerializedName("significance")
    private String significance;

    @SerializedName("coverImageUrl")
    private String coverImageUrl;

    @SerializedName("bestTime")
    private String bestTime;

    @SerializedName("estimatedMinutes")
    private Integer estimatedMinutes;

    @SerializedName("geofence")
    private GeofenceDto geofence;

    @SerializedName("landmarkCount")
    private int landmarkCount;

    public String getId() {
        return id;
    }

    public String getSlug() {
        return slug;
    }

    public String getName() {
        return name;
    }

    public String getArea() {
        return area;
    }

    public String getDistrict() {
        return district;
    }

    public String getSummary() {
        return summary;
    }

    public String getDescription() {
        return description;
    }

    public String getArchitecture() {
        return architecture;
    }

    public String getSignificance() {
        return significance;
    }

    public String getCoverImageUrl() {
        return coverImageUrl;
    }

    public String getBestTime() {
        return bestTime;
    }

    public Integer getEstimatedMinutes() {
        return estimatedMinutes;
    }

    public GeofenceDto getGeofence() {
        return geofence;
    }

    public int getLandmarkCount() {
        return landmarkCount;
    }
}
