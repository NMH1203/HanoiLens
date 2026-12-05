package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Public geofence presentation of a destination (circle around the site). */
public class GeofenceDto {

    @SerializedName("type")
    private String type;

    @SerializedName("center")
    private GeoPointDto center;

    @SerializedName("radiusMeters")
    private Integer radiusMeters;

    public String getType() {
        return type;
    }

    public GeoPointDto getCenter() {
        return center;
    }

    public Integer getRadiusMeters() {
        return radiusMeters;
    }
}
