package vn.edu.usth.hanoilens.location;

import androidx.annotation.NonNull;

/**
 * The one heritage the app is currently watching for (ADR 013): a circle around the destination's PUBLIC centre,
 * plus an expiry. It holds nothing about the user: no position, no route. Pure Java so it can be unit tested.
 */
public final class TrackingTarget {

    /** Default watch time after tapping "Chỉ đường" (UI_DESIGN P16): 3 hours. */
    public static final long DEFAULT_DURATION_MILLIS = 3L * 60L * 60L * 1000L;

    /** Smallest circle Play Services geofencing handles reliably. */
    public static final int MIN_RADIUS_METERS = 100;

    /** Used when the destination detail carries no geofence radius. */
    public static final int FALLBACK_RADIUS_METERS = 150;

    private static final double EARTH_RADIUS_METERS = 6_371_000d;

    private final String destinationId;
    private final String destinationName;
    private final double centerLatitude;
    private final double centerLongitude;
    private final int radiusMeters;
    private final long expiresAtMillis;

    public TrackingTarget(@NonNull String destinationId, @NonNull String destinationName,
                          double centerLatitude, double centerLongitude, int radiusMeters, long expiresAtMillis) {
        this.destinationId = destinationId;
        this.destinationName = destinationName;
        this.centerLatitude = centerLatitude;
        this.centerLongitude = centerLongitude;
        this.radiusMeters = Math.max(radiusMeters, MIN_RADIUS_METERS);
        this.expiresAtMillis = expiresAtMillis;
    }

    @NonNull
    public String getDestinationId() {
        return destinationId;
    }

    @NonNull
    public String getDestinationName() {
        return destinationName;
    }

    public double getCenterLatitude() {
        return centerLatitude;
    }

    public double getCenterLongitude() {
        return centerLongitude;
    }

    public int getRadiusMeters() {
        return radiusMeters;
    }

    public long getExpiresAtMillis() {
        return expiresAtMillis;
    }

    public boolean isExpired(long nowMillis) {
        return nowMillis >= expiresAtMillis;
    }

    public long remainingMillis(long nowMillis) {
        return Math.max(0L, expiresAtMillis - nowMillis);
    }

    /** True when the given device position is inside the circle. The position is only compared, never kept. */
    public boolean contains(double latitude, double longitude) {
        return distanceMeters(centerLatitude, centerLongitude, latitude, longitude) <= radiusMeters;
    }

    /** Great-circle (haversine) distance in metres. */
    public static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dPhi = Math.toRadians(lat2 - lat1);
        double dLambda = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dPhi / 2) * Math.sin(dPhi / 2)
                + Math.cos(phi1) * Math.cos(phi2) * Math.sin(dLambda / 2) * Math.sin(dLambda / 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1d, Math.sqrt(a)));
    }
}
