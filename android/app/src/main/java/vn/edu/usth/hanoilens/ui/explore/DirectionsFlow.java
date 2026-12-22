package vn.edu.usth.hanoilens.ui.explore;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.location.LocationManagerCompat;
import androidx.fragment.app.Fragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.location.GeofenceManager;
import vn.edu.usth.hanoilens.location.TrackingTarget;
import vn.edu.usth.hanoilens.util.MapIntents;

/**
 * "Chỉ đường" (ADR 013, UI_DESIGN P16/P44/P44b): ask for location (with the explanation first), arm ONE
 * on-device geofence around the heritage for 3 hours, then open the external map app.
 *
 * The map app is opened whatever the user answers: refusing location only means no automatic unlock.
 * Only the heritage's public coordinates are used here; the user's position is never read in this class.
 *
 * Create it as a field of the Fragment: the permission launchers must be registered before the fragment starts.
 */
final class DirectionsFlow {

    /** Public data of the heritage to walk to. */
    static final class Request {
        final String destinationId;
        final String name;
        final double latitude;
        final double longitude;
        final int radiusMeters;

        Request(@NonNull String destinationId, @NonNull String name, double latitude, double longitude,
                int radiusMeters) {
            this.destinationId = destinationId;
            this.name = name;
            this.latitude = latitude;
            this.longitude = longitude;
            this.radiusMeters = radiusMeters;
        }
    }

    private final Fragment fragment;
    private final ActivityResultLauncher<String[]> foregroundLauncher;
    private final ActivityResultLauncher<String> backgroundLauncher;
    private Request pending;

    DirectionsFlow(@NonNull Fragment fragment) {
        this.fragment = fragment;
        this.foregroundLauncher = fragment.registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(), result -> onForegroundResult());
        this.backgroundLauncher = fragment.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> armAndOpen());
    }

    void start(@NonNull Request request) {
        pending = request;
        Context context = fragment.requireContext();
        if (!hasFineLocation(context)) {
            showForegroundExplanation();
        } else {
            askBackgroundIfNeeded();
        }
    }

    /** Open the map again without restarting the tracking period. */
    void reopen(@NonNull Request request) {
        pending = request;
        openMapOnly();
    }

    // --- P44: location permission ------------------------------------------------------------------------

    private void showForegroundExplanation() {
        new MaterialAlertDialogBuilder(fragment.requireContext())
                .setTitle(R.string.permission_location_title)
                .setMessage(R.string.permission_location_body)
                .setPositiveButton(R.string.permission_allow, (dialog, which) -> foregroundLauncher.launch(permissions()))
                .setNegativeButton(R.string.permission_later, (dialog, which) -> openMapOnly())
                .setOnCancelListener(dialog -> openMapOnly())
                .show();
    }

    private void onForegroundResult() {
        if (pending == null || fragment.getView() == null) {
            return;
        }
        if (hasFineLocation(fragment.requireContext())) {
            askBackgroundIfNeeded();
            return;
        }
        boolean permanentlyDenied = !fragment.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION);
        Snackbar snackbar = Snackbar.make(fragment.requireView(), R.string.directions_permission_denied, Snackbar.LENGTH_LONG);
        if (permanentlyDenied) {
            snackbar.setAction(R.string.permission_open_settings, v -> openAppSettings());
        }
        snackbar.show();
        openMapOnly();
    }

    // --- P44b: background location -----------------------------------------------------------------------

    private void askBackgroundIfNeeded() {
        Context context = fragment.requireContext();
        GeofenceManager manager = GeofenceManager.getInstance(context);
        boolean needsBackground = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                != PackageManager.PERMISSION_GRANTED;
        if (!needsBackground || manager.wasBackgroundPromptShown()) {
            armAndOpen();
            return;
        }
        manager.markBackgroundPromptShown();
        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.permission_background_title)
                .setMessage(R.string.permission_background_body)
                .setPositiveButton(R.string.permission_background_allow_always,
                        (dialog, which) -> backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                // "Chỉ khi dùng app": arrival is then detected only while the app is open (decided 2026-11-10).
                .setNegativeButton(R.string.permission_background_while_in_use, (dialog, which) -> armAndOpen())
                .setOnCancelListener(dialog -> armAndOpen())
                .show();
    }

    // --- arm the geofence, open the map ------------------------------------------------------------------

    private void armAndOpen() {
        final Request request = pending;
        if (request == null || fragment.getView() == null) {
            return;
        }
        Context context = fragment.requireContext();
        if (hasFineLocation(context)) {
            if (!isGpsOn(context)) {
                Snackbar.make(fragment.requireView(), R.string.directions_gps_off, Snackbar.LENGTH_LONG).show();
            }
            TrackingTarget target = new TrackingTarget(request.destinationId, request.name,
                    request.latitude, request.longitude, request.radiusMeters,
                    System.currentTimeMillis() + TrackingTarget.DEFAULT_DURATION_MILLIS);
            GeofenceManager.getInstance(context).arm(target, new GeofenceManager.ArmCallback() {
                @Override
                public void onArmed() {
                    // Nothing to show: the "Đang theo dõi" banner already reflects the active target.
                }

                @Override
                public void onFailed() {
                    View view = fragment.getView();
                    if (view != null) {
                        Snackbar.make(view, R.string.directions_tracking_failed, Snackbar.LENGTH_LONG).show();
                    }
                }
            });
        }
        openMapOnly();
    }

    private void openMapOnly() {
        Request request = pending;
        if (request == null || fragment.getView() == null) {
            return;
        }
        boolean opened = MapIntents.openDirections(fragment.requireContext(), request.latitude, request.longitude,
                request.name);
        if (!opened) {
            Snackbar.make(fragment.requireView(), R.string.preview_directions_unavailable, Snackbar.LENGTH_LONG).show();
        }
    }

    // --- helpers -----------------------------------------------------------------------------------------

    private static String[] permissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.POST_NOTIFICATIONS};
        }
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
    }

    private static boolean hasFineLocation(Context context) {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private static boolean isGpsOn(Context context) {
        LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        return manager != null && LocationManagerCompat.isLocationEnabled(manager);
    }

    private void openAppSettings() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", fragment.requireContext().getPackageName(), null));
        fragment.startActivity(intent);
    }
}
