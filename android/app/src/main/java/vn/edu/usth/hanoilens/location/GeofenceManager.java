package vn.edu.usth.hanoilens.location;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.google.android.gms.location.Geofence;
import com.google.android.gms.location.GeofencingClient;
import com.google.android.gms.location.GeofencingRequest;
import com.google.android.gms.location.LocationServices;

/**
 * ADR 013: after the user taps "Chỉ đường" the app watches ONE circle around that heritage for a limited time.
 * The circle is removed when the user stops tracking, when arrival is confirmed, or when it expires.
 *
 * Privacy (SECURITY.md, Android PR checklist): this class stores only public heritage data (id, name, centre,
 * radius, expiry). The device position is delivered to {@link GeofenceBroadcastReceiver}, used in memory for one
 * arrival check and discarded. Nothing here logs or persists a position.
 */
public final class GeofenceManager {

    public interface ArmCallback {
        void onArmed();

        void onFailed();
    }

    private static final String PREFS = "hanoilens_tracking";
    private static final String KEY_ID = "destination_id";
    private static final String KEY_NAME = "destination_name";
    private static final String KEY_LAT = "center_lat";
    private static final String KEY_LNG = "center_lng";
    private static final String KEY_RADIUS = "radius_m";
    private static final String KEY_EXPIRES = "expires_at";
    private static final String KEY_BACKGROUND_PROMPT_SHOWN = "background_prompt_shown";
    static final String ACTION_GEOFENCE_EVENT = "vn.edu.usth.hanoilens.action.GEOFENCE_EVENT";

    private static volatile GeofenceManager instance;

    private final Context appContext;
    private final SharedPreferences prefs;
    private final GeofencingClient client;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MutableLiveData<TrackingTarget> activeTarget = new MutableLiveData<>(null);
    private final Runnable expiryRunnable = this::expireIfNeeded;

    private GeofenceManager(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.client = LocationServices.getGeofencingClient(appContext);
        restore();
    }

    @NonNull
    public static GeofenceManager getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (GeofenceManager.class) {
                if (instance == null) {
                    instance = new GeofenceManager(context);
                }
            }
        }
        return instance;
    }

    /** The heritage being watched, or null. Observers see null as soon as tracking stops or expires. */
    @NonNull
    public LiveData<TrackingTarget> getActiveTarget() {
        return activeTarget;
    }

    @Nullable
    public TrackingTarget getActive() {
        expireIfNeeded();
        return activeTarget.getValue();
    }

    /** Arms the single circle (replacing any earlier one). The caller must already hold the location permission. */
    @SuppressLint("MissingPermission")
    public void arm(@NonNull TrackingTarget target, @NonNull ArmCallback callback) {
        stop();
        persist(target);
        activeTarget.setValue(target);
        handler.postDelayed(expiryRunnable, target.remainingMillis(System.currentTimeMillis()));

        Geofence geofence = new Geofence.Builder()
                .setRequestId(target.getDestinationId())
                .setCircularRegion(target.getCenterLatitude(), target.getCenterLongitude(), target.getRadiusMeters())
                .setExpirationDuration(Math.max(1L, target.remainingMillis(System.currentTimeMillis())))
                .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
                .build();
        GeofencingRequest request = new GeofencingRequest.Builder()
                .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
                .addGeofence(geofence)
                .build();
        try {
            client.addGeofences(request, pendingIntent())
                    .addOnSuccessListener(unused -> callback.onArmed())
                    .addOnFailureListener(error -> {
                        stop();
                        callback.onFailed();
                    });
        } catch (SecurityException missingPermission) {
            stop();
            callback.onFailed();
        }
    }

    /** Removes the circle and forgets the target: used for "Dừng theo dõi", arrival and expiry. */
    public void stop() {
        handler.removeCallbacks(expiryRunnable);
        client.removeGeofences(pendingIntent());
        prefs.edit()
                .remove(KEY_ID).remove(KEY_NAME).remove(KEY_LAT).remove(KEY_LNG)
                .remove(KEY_RADIUS).remove(KEY_EXPIRES)
                .apply();
        if (activeTarget.getValue() != null) {
            activeTarget.setValue(null);
        }
    }

    /** True if the P44b explanation for background location was already shown once. */
    public boolean wasBackgroundPromptShown() {
        return prefs.getBoolean(KEY_BACKGROUND_PROMPT_SHOWN, false);
    }

    public void markBackgroundPromptShown() {
        prefs.edit().putBoolean(KEY_BACKGROUND_PROMPT_SHOWN, true).apply();
    }

    private void expireIfNeeded() {
        TrackingTarget target = activeTarget.getValue();
        if (target != null && target.isExpired(System.currentTimeMillis())) {
            stop();
        }
    }

    /** After a process restart: reload the public target; an expired one is cleaned up right away. */
    private void restore() {
        String id = prefs.getString(KEY_ID, null);
        long expiresAt = prefs.getLong(KEY_EXPIRES, 0L);
        if (id == null) {
            return;
        }
        TrackingTarget target = new TrackingTarget(
                id,
                prefs.getString(KEY_NAME, ""),
                Double.longBitsToDouble(prefs.getLong(KEY_LAT, 0L)),
                Double.longBitsToDouble(prefs.getLong(KEY_LNG, 0L)),
                prefs.getInt(KEY_RADIUS, TrackingTarget.FALLBACK_RADIUS_METERS),
                expiresAt);
        if (target.isExpired(System.currentTimeMillis())) {
            stop();
            return;
        }
        activeTarget.setValue(target);
        handler.postDelayed(expiryRunnable, target.remainingMillis(System.currentTimeMillis()));
    }

    private void persist(@NonNull TrackingTarget target) {
        prefs.edit()
                .putString(KEY_ID, target.getDestinationId())
                .putString(KEY_NAME, target.getDestinationName())
                .putLong(KEY_LAT, Double.doubleToRawLongBits(target.getCenterLatitude()))
                .putLong(KEY_LNG, Double.doubleToRawLongBits(target.getCenterLongitude()))
                .putInt(KEY_RADIUS, target.getRadiusMeters())
                .putLong(KEY_EXPIRES, target.getExpiresAtMillis())
                .apply();
    }

    private PendingIntent pendingIntent() {
        Intent intent = new Intent(appContext, GeofenceBroadcastReceiver.class).setAction(ACTION_GEOFENCE_EVENT);
        // Play Services fills in the geofence event extras, so the PendingIntent has to be mutable on Android 12+.
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? PendingIntent.FLAG_MUTABLE : 0);
        return PendingIntent.getBroadcast(appContext, 0, intent, flags);
    }
}
