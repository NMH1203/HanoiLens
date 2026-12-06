package vn.edu.usth.hanoilens.location;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;

/**
 * Debug-only tool (BRIEF §7, UI_DESIGN P43): plays a fake walking route that ends at the watched heritage, so
 * "tự mở khóa" can be tested without leaving the desk. Each fake fix is checked against the watched circle in
 * memory and, once inside, goes through the SAME {@link ArrivalProcessor} the real geofence uses.
 *
 * Fixes are generated, compared and handed on; they are never stored or logged.
 */
public final class LocationSimulator {

    private static final int ROUTE_STEPS = 12;
    private static final double START_DISTANCE_METERS = 900d;
    private static final long TICK_MILLIS = 1000L;
    private static final float FIX_ACCURACY_METERS = 15f;
    /** The route starts south-west of the heritage. */
    private static final double START_BEARING_DEGREES = 225d;
    private static final double METERS_PER_DEGREE_LATITUDE = 111_320d;

    private static volatile LocationSimulator instance;

    private final Context appContext;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private double[][] route;
    private int nextIndex;
    private boolean running;

    private final Runnable ticker = this::tick;

    private LocationSimulator(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
    }

    @NonNull
    public static LocationSimulator getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (LocationSimulator.class) {
                if (instance == null) {
                    instance = new LocationSimulator(context);
                }
            }
        }
        return instance;
    }

    /** Only debuggable builds may simulate a position. */
    public static boolean isAvailable(@NonNull Context context) {
        return (context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    public boolean isRunning() {
        return running;
    }

    /** Starts the walk towards the currently watched heritage; does nothing if nothing is watched. */
    public void start() {
        if (!isAvailable(appContext) || running) {
            return;
        }
        TrackingTarget target = GeofenceManager.getInstance(appContext).getActive();
        if (target == null) {
            return;
        }
        route = buildRoute(target.getCenterLatitude(), target.getCenterLongitude(), START_DISTANCE_METERS, ROUTE_STEPS);
        nextIndex = 0;
        running = true;
        handler.post(ticker);
    }

    public void stop() {
        running = false;
        handler.removeCallbacks(ticker);
    }

    private void tick() {
        if (!running) {
            return;
        }
        // Stops by itself once tracking ended: arrived, "Dừng theo dõi" or expired.
        TrackingTarget target = GeofenceManager.getInstance(appContext).getActive();
        if (target == null || nextIndex >= route.length) {
            stop();
            return;
        }
        double[] fix = route[nextIndex++];
        if (target.contains(fix[0], fix[1])) {
            ArrivalProcessor.getInstance(appContext)
                    .process(fix[0], fix[1], FIX_ACCURACY_METERS, System.currentTimeMillis(), null);
        }
        handler.postDelayed(ticker, TICK_MILLIS);
    }

    /**
     * A straight fake route of {@code steps} fixes. It starts {@code startDistanceMeters} away from the heritage
     * (south-west of it) and its last fix is the heritage centre. Each fix is {@code {latitude, longitude}}.
     */
    @NonNull
    static double[][] buildRoute(double destinationLat, double destinationLng, double startDistanceMeters, int steps) {
        double bearing = Math.toRadians(START_BEARING_DEGREES);
        double metersPerDegreeLongitude = METERS_PER_DEGREE_LATITUDE * Math.cos(Math.toRadians(destinationLat));
        double startLat = destinationLat + Math.cos(bearing) * startDistanceMeters / METERS_PER_DEGREE_LATITUDE;
        double startLng = destinationLng + Math.sin(bearing) * startDistanceMeters / metersPerDegreeLongitude;
        int count = Math.max(2, steps);
        double[][] fixes = new double[count][2];
        for (int i = 0; i < count; i++) {
            double fraction = (double) i / (count - 1);
            fixes[i][0] = startLat + (destinationLat - startLat) * fraction;
            fixes[i][1] = startLng + (destinationLng - startLng) * fraction;
        }
        return fixes;
    }
}
