package vn.edu.usth.hanoilens.ui.explore;

import android.content.Context;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.ViewTrackingBannerBinding;
import vn.edu.usth.hanoilens.location.GeofenceManager;
import vn.edu.usth.hanoilens.location.LocationSimulator;
import vn.edu.usth.hanoilens.location.TrackingTarget;

/**
 * Binds the "Đang theo dõi để tự mở khóa khi bạn tới {di sản}" banner (UI_DESIGN P16) to the watched heritage.
 * It disappears by itself when tracking stops, arrival is confirmed or the 3 hours run out.
 */
final class TrackingBannerController {

    private TrackingBannerController() {
    }

    /**
     * @param onlyForDestinationId show the banner only while this heritage is the watched one (P10b);
     *                             null shows it for any watched heritage (P06).
     */
    static void bind(@NonNull Fragment fragment, @NonNull ViewTrackingBannerBinding banner,
                     @Nullable String onlyForDestinationId) {
        Context context = fragment.requireContext().getApplicationContext();
        GeofenceManager manager = GeofenceManager.getInstance(context);

        manager.getActiveTarget().observe(fragment.getViewLifecycleOwner(), target -> {
            boolean show = target != null
                    && (onlyForDestinationId == null || onlyForDestinationId.equals(target.getDestinationId()));
            banner.getRoot().setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) {
                banner.tvTrackingMessage.setText(
                        fragment.getString(R.string.tracking_banner_message, target.getDestinationName()));
            }
        });

        banner.btnTrackingStop.setOnClickListener(v -> {
            TrackingTarget target = manager.getActive();
            if (target == null) return;
            new MaterialAlertDialogBuilder(fragment.requireContext())
                    .setTitle(R.string.tracking_stop_title)
                    .setMessage(R.string.tracking_stop_message)
                    .setPositiveButton(R.string.tracking_stop, (dialog, which) -> {
                        if (manager.getActive() != target) return;
                        LocationSimulator.getInstance(context).stop();
                        manager.stop();
                    })
                    .setNegativeButton(R.string.visit_flow_cancel, null)
                    .show();
        });

        boolean simulatorAvailable = LocationSimulator.isAvailable(context);
        banner.btnTrackingSimulate.setVisibility(simulatorAvailable ? View.VISIBLE : View.GONE);
        banner.btnTrackingSimulate.setOnClickListener(v -> LocationSimulator.getInstance(context).start());
    }
}
