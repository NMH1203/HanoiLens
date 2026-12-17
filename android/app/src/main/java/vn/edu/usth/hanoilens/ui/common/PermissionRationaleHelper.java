package vn.edu.usth.hanoilens.ui.common;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import vn.edu.usth.hanoilens.R;

/**
 * Reusable P44 &amp; P44b Permission Rationale presenter (UI_DESIGN §11.4 G / ADR 013 / T54).
 *
 * <p>Explains why Hanoi Lens needs Location, Background Location, Camera, Media Storage, or
 * Notifications before invoking the system prompt, and automatically switches to "Mở cài đặt"
 * when a permission has been permanently denied.
 */
public final class PermissionRationaleHelper {

    public enum PermissionKind {
        LOCATION_FOREGROUND,
        LOCATION_BACKGROUND,
        CAMERA,
        MEDIA_STORAGE,
        NOTIFICATIONS
    }

    public interface RationaleCallback {
        /** Invoked when the user taps Allow and the caller should launch the system permission request. */
        void onProceedToSystemPrompt(@NonNull String androidPermission);

        /** Invoked when the user defers ("Để sau" / "Chỉ khi dùng app"). */
        default void onDeferred() {
        }
    }

    private static final String PREFS_NAME = "hanoilens_permission_prefs";

    private PermissionRationaleHelper() {
    }

    @Nullable
    public static String androidPermissionFor(@NonNull PermissionKind kind) {
        switch (kind) {
            case LOCATION_FOREGROUND:
                return Manifest.permission.ACCESS_FINE_LOCATION;
            case LOCATION_BACKGROUND:
                return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        ? Manifest.permission.ACCESS_BACKGROUND_LOCATION
                        : Manifest.permission.ACCESS_FINE_LOCATION;
            case CAMERA:
                return Manifest.permission.CAMERA;
            case MEDIA_STORAGE:
                return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        ? null // Scoped storage via MediaStore requires no runtime permission on API 29+
                        : Manifest.permission.WRITE_EXTERNAL_STORAGE;
            case NOTIFICATIONS:
                return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                        ? Manifest.permission.POST_NOTIFICATIONS
                        : null;
            default:
                return null;
        }
    }

    public static boolean isGranted(@NonNull Context context, @NonNull PermissionKind kind) {
        String perm = androidPermissionFor(kind);
        if (perm == null) {
            return true;
        }
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean isPermanentlyDenied(
            @NonNull Activity activity, @NonNull PermissionKind kind) {
        String perm = androidPermissionFor(kind);
        if (perm == null || isGranted(activity, kind)) {
            return false;
        }
        SharedPreferences prefs =
                activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        boolean askedBefore = prefs.getBoolean("asked_" + perm, false);
        return askedBefore && !ActivityCompat.shouldShowRequestPermissionRationale(activity, perm);
    }

    public static void markPermissionAsked(@NonNull Context context, @NonNull String permission) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("asked_" + permission, true)
                .apply();
    }

    public static void showRationale(
            @NonNull Activity activity,
            @NonNull PermissionKind kind,
            @NonNull RationaleCallback callback) {
        final String perm = androidPermissionFor(kind);
        if (perm == null || isGranted(activity, kind)) {
            if (perm != null) {
                callback.onProceedToSystemPrompt(perm);
            }
            return;
        }

        boolean permanentlyDenied = isPermanentlyDenied(activity, kind);
        int titleRes = titleResFor(kind);
        int bodyRes = bodyResFor(kind);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
                .setTitle(titleRes)
                .setMessage(bodyRes);

        if (permanentlyDenied) {
            builder.setPositiveButton(R.string.permission_open_settings,
                            (d, w) -> openAppSettings(activity))
                    .setNegativeButton(R.string.permission_later,
                            (d, w) -> callback.onDeferred());
        } else if (kind == PermissionKind.LOCATION_BACKGROUND) {
            // P44b (ADR 013): "Cho phép mọi lúc" vs "Chỉ khi dùng app"
            builder.setPositiveButton(R.string.permission_background_allow_always, (d, w) -> {
                        markPermissionAsked(activity, perm);
                        callback.onProceedToSystemPrompt(perm);
                    })
                    .setNegativeButton(R.string.permission_background_while_in_use,
                            (d, w) -> callback.onDeferred());
        } else {
            builder.setPositiveButton(R.string.permission_allow, (d, w) -> {
                        markPermissionAsked(activity, perm);
                        callback.onProceedToSystemPrompt(perm);
                    })
                    .setNegativeButton(R.string.permission_later,
                            (d, w) -> callback.onDeferred());
        }
        builder.show();
    }

    public static void openAppSettings(@NonNull Context context) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.fromParts("package", context.getPackageName(), null));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    private static int titleResFor(@NonNull PermissionKind kind) {
        switch (kind) {
            case LOCATION_BACKGROUND:
                return R.string.permission_background_title;
            case CAMERA:
                return R.string.perm_camera_title;
            case MEDIA_STORAGE:
                return R.string.perm_storage_title;
            case NOTIFICATIONS:
                return R.string.perm_notifications_title;
            case LOCATION_FOREGROUND:
            default:
                return R.string.permission_location_title;
        }
    }

    private static int bodyResFor(@NonNull PermissionKind kind) {
        switch (kind) {
            case LOCATION_BACKGROUND:
                return R.string.permission_background_body;
            case CAMERA:
                return R.string.perm_camera_body;
            case MEDIA_STORAGE:
                return R.string.perm_storage_body;
            case NOTIFICATIONS:
                return R.string.perm_notifications_body;
            case LOCATION_FOREGROUND:
            default:
                return R.string.permission_location_body;
        }
    }
}
