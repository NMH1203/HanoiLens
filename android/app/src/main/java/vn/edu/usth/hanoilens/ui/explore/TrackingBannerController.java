package vn.edu.usth.hanoilens.ui.explore;

import android.content.Context;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.ViewTrackingBannerBinding;
import vn.edu.usth.hanoilens.location.GeofenceManager;
import vn.edu.usth.hanoilens.location.LocationSimulator;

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
            LocationSimulator.getInstance(context).stop();
            manager.stop();
        });

        boolean simulatorAvailable = LocationSimulator.isAvailable(context);
        banner.btnTrackingSimulate.setVisibility(simulatorAvailable ? View.VISIBLE : View.GONE);
        banner.btnTrackingSimulate.setOnClickListener(v -> LocationSimulator.getInstance(context).start());
    }
}
