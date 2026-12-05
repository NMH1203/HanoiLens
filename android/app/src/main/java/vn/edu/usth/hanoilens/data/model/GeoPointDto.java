package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Public coordinates of a heritage or landmark (never the user's position). */
public class GeoPointDto {

    @SerializedName("latitude")
    private double latitude;

    @SerializedName("longitude")
    private double longitude;

    public double getLatitude() {
        return latitude;
    }

    public double getLongitude() {
        return longitude;
    }
}
