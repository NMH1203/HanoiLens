package vn.edu.usth.hanoilens;

import android.app.Application;
import vn.edu.usth.hanoilens.data.local.TokenManager;
import vn.edu.usth.hanoilens.data.repository.OfflineUploadQueueManager;
import vn.edu.usth.hanoilens.location.AppForegroundTracker;
import vn.edu.usth.hanoilens.location.ArrivalNotifier;
import vn.edu.usth.hanoilens.location.GeofenceManager;
import vn.edu.usth.hanoilens.util.AppLocaleManager;
import vn.edu.usth.hanoilens.util.ThemeModeManager;

/**
 * Custom Application class for Hanoi Lens Android client.
 * Handles application-level initializations.
 */
public class HanoiLensApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        ThemeModeManager.applySavedTheme(this);
        AppLocaleManager.applySaved(this);
        AppForegroundTracker.register(this);
        ArrivalNotifier.createChannel(this);
        // Reloads the watched heritage after a process restart and removes an expired geofence right away.
        GeofenceManager.getInstance(this);
        OfflineUploadQueueManager uploads = OfflineUploadQueueManager.getInstance(this);
        uploads.registerNetworkCallback(this);
        TokenManager tokens = TokenManager.getInstance(this);
        if (hasStoredToken(tokens.getAccessToken()) || hasStoredToken(tokens.getRefreshToken())) {
            uploads.drainQueueAsync();
        }
    }

    private static boolean hasStoredToken(String token) {
        return token != null && !token.trim().isEmpty();
    }
}
