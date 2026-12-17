package vn.edu.usth.hanoilens.ui.common;

import android.app.Activity;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import vn.edu.usth.hanoilens.R;

/**
 * P46 Blocking Session-Expired Dialog (UI_DESIGN §7.4 A2 / §11.4 G / T55).
 *
 * <p>Prevents stacked duplicate dialogs when concurrent requests trigger 401 refresh expiry,
 * reassures the user that queued offline photos remain safe on device, and routes back to sign-in.
 */
public final class SessionExpiredDialogHelper {

    private static AlertDialog activeDialog;

    private SessionExpiredDialogHelper() {
    }

    public static synchronized void showBlockingDialog(
            @NonNull Activity activity, @NonNull Runnable onReauthenticate) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (activeDialog != null && activeDialog.isShowing()) {
            return;
        }
        activeDialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.sys_session_expired_title)
                .setMessage(R.string.sys_session_expired_body)
                .setCancelable(false)
                .setPositiveButton(R.string.sys_session_expired_relogin, (dialog, which) -> {
                    synchronized (SessionExpiredDialogHelper.class) {
                        activeDialog = null;
                    }
                    onReauthenticate.run();
                })
                .create();
        activeDialog.setCanceledOnTouchOutside(false);
        activeDialog.show();
    }
}
