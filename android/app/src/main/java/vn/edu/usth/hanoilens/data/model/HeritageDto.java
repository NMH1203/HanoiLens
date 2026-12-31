package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** openapi.yaml schema DestinationDetail (only what the heritage explore page needs). */
public class HeritageDto {
    public static class Geofence {
        @SerializedName("center") private GeoPointDto center;
        @SerializedName("radiusMeters") private int radiusMeters;

        public GeoPointDto getCenter() { return center; }
        public int getRadiusMeters() { return radiusMeters; }
    }

    @SerializedName("id") private String id;
    @SerializedName("name") private String name;
    @SerializedName("area") private String area;
    @SerializedName("district") private String district;
    @SerializedName("summary") private String summary;
    @SerializedName("description") private String description;
    @SerializedName("coverImageUrl") private String coverImageUrl;
    @SerializedName("bestTime") private String bestTime;
    @SerializedName("estimatedMinutes") private int estimatedMinutes;
    @SerializedName("landmarkCount") private int landmarkCount;
    @SerializedName("geofence") private Geofence geofence;

    public String getId() { return id; }
    public String getName() { return name; }
    public String getArea() { return area; }
    public String getDistrict() { return district; }
    public String getSummary() { return summary; }
    public String getDescription() { return description; }
    public String getCoverImageUrl() { return coverImageUrl; }
    public String getBestTime() { return bestTime; }
    public int getEstimatedMinutes() { return estimatedMinutes; }
    public int getLandmarkCount() { return landmarkCount; }
    public Geofence getGeofence() { return geofence; }
}
