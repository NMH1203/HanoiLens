package vn.edu.usth.hanoilens.ui.common;

import android.view.View;
import androidx.annotation.NonNull;
import com.google.android.material.snackbar.Snackbar;
import vn.edu.usth.hanoilens.R;

/**
 * Shared HTTP 429 rate-limit feedback helper implementing UI_DESIGN §7.3 N8 (T55).
 */
public final class RateLimitFeedback {

    private RateLimitFeedback() {
    }

    public static void showRateLimitedSnackbar(@NonNull View anchorView, int retryAfterSeconds) {
        int wait = Math.max(1, retryAfterSeconds);
        String msg = anchorView.getContext().getString(R.string.sys_rate_limit_general, wait);
        Snackbar.make(anchorView, msg, Snackbar.LENGTH_LONG).show();
    }
}
