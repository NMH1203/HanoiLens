package vn.edu.usth.hanoilens;

import android.app.Application;
import vn.edu.usth.hanoilens.location.AppForegroundTracker;
import vn.edu.usth.hanoilens.location.ArrivalNotifier;
import vn.edu.usth.hanoilens.location.GeofenceManager;

/**
 * Custom Application class for Hanoi Lens Android client.
 * Handles application-level initializations.
 */
public class HanoiLensApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        AppForegroundTracker.register(this);
        ArrivalNotifier.createChannel(this);
        // Reloads the watched heritage after a process restart and removes an expired geofence right away.
        GeofenceManager.getInstance(this);
    }
}
