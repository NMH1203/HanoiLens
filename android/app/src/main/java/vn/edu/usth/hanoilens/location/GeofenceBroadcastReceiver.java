package vn.edu.usth.hanoilens.location;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import com.google.android.gms.location.Geofence;
import com.google.android.gms.location.GeofencingEvent;

/**
 * Receives the Play Services geofence event (works even when the user is in Google Maps, if background
 * location was allowed). The triggering location is used for one arrival check in memory and never stored.
 */
public class GeofenceBroadcastReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        GeofencingEvent event = GeofencingEvent.fromIntent(intent);
        if (event == null || event.hasError()
                || event.getGeofenceTransition() != Geofence.GEOFENCE_TRANSITION_ENTER) {
            return;
        }
        final PendingResult pending = goAsync();
        ArrivalProcessor processor = ArrivalProcessor.getInstance(context);
        Location location = event.getTriggeringLocation();
        if (location != null) {
            processor.processLocation(location, pending::finish);
        } else {
            processor.processFromDevice(context, pending::finish);
        }
    }
}
