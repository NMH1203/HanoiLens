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
    @SerializedName("summary") private String summary;
    @SerializedName("description") private String description;
    @SerializedName("estimatedMinutes") private int estimatedMinutes;
    @SerializedName("landmarkCount") private int landmarkCount;
    @SerializedName("geofence") private Geofence geofence;

    public String getId() { return id; }
    public String getName() { return name; }
    public String getSummary() { return summary; }
    public String getDescription() { return description; }
    public int getEstimatedMinutes() { return estimatedMinutes; }
    public int getLandmarkCount() { return landmarkCount; }
    public Geofence getGeofence() { return geofence; }
}
