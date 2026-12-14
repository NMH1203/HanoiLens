package vn.edu.usth.hanoilens.ui.common;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.CountDownTimer;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.ViewFullscreenStateBinding;

/**
 * Reusable P45 full-screen &amp; inline state component implementing UI_DESIGN §7 (T55):
 * <ul>
 *   <li>{@code L2 / L3}: Skeleton loading + slow-network hint &amp; cancel action</li>
 *   <li>{@code E1–E7}: Empty states with contextual copy and optional CTA</li>
 *   <li>{@code N1}: Sticky offline-with-cache warning banner</li>
 *   <li>{@code N2}: Offline without cache ("Thử lại" + "Mở Nhật ký đã lưu")</li>
 *   <li>{@code N5}: Server timeout / unreachable</li>
 *   <li>{@code N6}: HTTP 500 with {@code X-Request-Id} display and clipboard copy</li>
 *   <li>{@code N7}: HTTP 503 maintenance respecting {@code Retry-After} countdown lock</li>
 *   <li>{@code A5 / A6}: HTTP 403 Forbidden and HTTP 404 Not Found</li>
 * </ul>
 */
public class StateView extends FrameLayout {

    private final ViewFullscreenStateBinding binding;
    private CountDownTimer maintenanceTimer;

    public StateView(@NonNull Context context) {
        this(context, null);
    }

    public StateView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public StateView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        binding = ViewFullscreenStateBinding.inflate(LayoutInflater.from(context), this, true);
    }

    public void hideAll() {
        cancelMaintenanceTimer();
        binding.layoutStateLoading.setVisibility(View.GONE);
        binding.layoutStateBody.setVisibility(View.GONE);
        setVisibility(binding.cardOfflineInlineBanner.getVisibility() == View.VISIBLE
                ? View.VISIBLE : View.GONE);
    }

    /** N1: Sticky top warning banner when offline but Room cached content is shown. */
    public void setOfflineCachedBannerVisible(boolean visible) {
        binding.cardOfflineInlineBanner.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible) {
            setVisibility(View.VISIBLE);
        } else if (binding.layoutStateLoading.getVisibility() == View.GONE
                && binding.layoutStateBody.getVisibility() == View.GONE) {
            setVisibility(View.GONE);
        }
    }

    /** L2: Initial skeleton + loading indicator. */
    public void showLoading() {
        cancelMaintenanceTimer();
        setVisibility(View.VISIBLE);
        binding.layoutStateBody.setVisibility(View.GONE);
        binding.layoutStateLoading.setVisibility(View.VISIBLE);
        binding.tvLoadingHint.setText(R.string.sys_loading_default);
        binding.btnLoadingCancel.setVisibility(View.GONE);
    }

    /** L3: Slow network (>10 s) loading state with Cancel option. */
    public void showSlowLoading(@Nullable Runnable onCancel) {
        showLoading();
        binding.tvLoadingHint.setText(R.string.sys_loading_slow_hint);
        if (onCancel != null) {
            binding.btnLoadingCancel.setVisibility(View.VISIBLE);
            binding.btnLoadingCancel.setOnClickListener(v -> onCancel.run());
        }
    }

    /** E1–E7: Empty state with custom title, body, and optional primary action. */
    public void showEmpty(
            @NonNull CharSequence title,
            @NonNull CharSequence description,
            @Nullable CharSequence primaryActionLabel,
            @Nullable Runnable onPrimaryAction) {
        prepareBodyState("○", R.color.secondary_container, R.color.on_secondary_container);
        binding.tvStateTitle.setText(title);
        binding.tvStateDescription.setText(description);
        if (primaryActionLabel != null && onPrimaryAction != null) {
            binding.btnStatePrimary.setVisibility(View.VISIBLE);
            binding.btnStatePrimary.setEnabled(true);
            binding.btnStatePrimary.setText(primaryActionLabel);
            binding.btnStatePrimary.setOnClickListener(v -> onPrimaryAction.run());
        } else {
            binding.btnStatePrimary.setVisibility(View.GONE);
        }
        binding.btnStateSecondary.setVisibility(View.GONE);
    }

    /** N2: Offline with no cached content available. */
    public void showOfflineNoCache(
            @Nullable Runnable onRetry, @Nullable Runnable onOpenSavedJournal) {
        prepareBodyState("☁", R.color.warning_container, R.color.on_warning_container);
        binding.tvStateTitle.setText(R.string.sys_offline_title);
        binding.tvStateDescription.setText(R.string.sys_offline_body);
        bindPrimary(getContext().getString(R.string.action_retry), onRetry);
        if (onOpenSavedJournal != null) {
            binding.btnStateSecondary.setVisibility(View.VISIBLE);
            binding.btnStateSecondary.setText(R.string.sys_offline_open_journal);
            binding.btnStateSecondary.setOnClickListener(v -> onOpenSavedJournal.run());
        } else {
            binding.btnStateSecondary.setVisibility(View.GONE);
        }
    }

    /** N5: Server timeout / DNS unreachable. */
    public void showServerTimeout(@Nullable Runnable onRetry) {
        prepareBodyState("!", R.color.error_container, R.color.on_error_container);
        binding.tvStateTitle.setText(R.string.state_server_error_title);
        binding.tvStateDescription.setText(R.string.state_server_error_body);
        bindPrimary(getContext().getString(R.string.action_retry), onRetry);
        binding.btnStateSecondary.setVisibility(View.GONE);
    }

    /** N6: HTTP 500 with {@code X-Request-Id} display and copy-to-clipboard action. */
    public void showServerError500(@Nullable String requestId, @Nullable Runnable onRetry) {
        prepareBodyState("!", R.color.error_container, R.color.on_error_container);
        binding.tvStateTitle.setText(R.string.sys_error_500_title);
        binding.tvStateDescription.setText(R.string.sys_error_500_body);
        bindPrimary(getContext().getString(R.string.action_retry), onRetry);

        if (requestId != null && !requestId.trim().isEmpty()) {
            final String cleanId = requestId.trim();
            binding.cardStateRequestId.setVisibility(View.VISIBLE);
            binding.tvStateRequestId.setText(
                    getContext().getString(R.string.sys_error_request_id_format, cleanId));
            binding.btnStateSecondary.setVisibility(View.VISIBLE);
            binding.btnStateSecondary.setText(R.string.sys_error_copy_id);
            binding.btnStateSecondary.setOnClickListener(v -> copyRequestId(cleanId));
        } else {
            binding.cardStateRequestId.setVisibility(View.GONE);
            binding.btnStateSecondary.setVisibility(View.GONE);
        }
    }

    /** N7: HTTP 503 maintenance honoring {@code Retry-After} countdown lock. */
    public void showMaintenance503(int retryAfterSeconds, @Nullable Runnable onRetry) {
        prepareBodyState("⏳", R.color.warning_container, R.color.on_warning_container);
        int safeSeconds = Math.max(0, retryAfterSeconds);
        int minutes = Math.max(1, (safeSeconds + 59) / 60);
        binding.tvStateTitle.setText(R.string.sys_maintenance_title);
        binding.tvStateDescription.setText(
                getContext().getString(R.string.sys_maintenance_body_minutes, minutes));
        binding.btnStateSecondary.setVisibility(View.GONE);

        bindPrimary(getContext().getString(R.string.action_retry), onRetry);
        if (safeSeconds > 0) {
            binding.btnStatePrimary.setEnabled(false);
            binding.btnStatePrimary.setText(getContext().getString(
                    R.string.sys_maintenance_retry_countdown, safeSeconds));
            maintenanceTimer = new CountDownTimer(safeSeconds * 1000L, 1000L) {
                @Override
                public void onTick(long millisUntilFinished) {
                    int remaining = Math.max(1, (int) ((millisUntilFinished + 999L) / 1000L));
                    binding.btnStatePrimary.setText(getContext().getString(
                            R.string.sys_maintenance_retry_countdown, remaining));
                }

                @Override
                public void onFinish() {
                    binding.btnStatePrimary.setEnabled(true);
                    binding.btnStatePrimary.setText(R.string.action_retry);
                }
            }.start();
        }
    }

    /** A5: HTTP 403 Forbidden. */
    public void showForbidden403(@Nullable Runnable onGoHome) {
        prepareBodyState("⊘", R.color.error_container, R.color.on_error_container);
        binding.tvStateTitle.setText(R.string.sys_forbidden_403_title);
        binding.tvStateDescription.setText(R.string.sys_forbidden_403_body);
        bindPrimary(getContext().getString(R.string.sys_action_go_home), onGoHome);
        binding.btnStateSecondary.setVisibility(View.GONE);
    }

    /** A6: HTTP 404 Not Found. */
    public void showNotFound404(@Nullable Runnable onGoBack) {
        prepareBodyState("?", R.color.surface_container_high, R.color.on_surface);
        binding.tvStateTitle.setText(R.string.sys_not_found_404_title);
        binding.tvStateDescription.setText(R.string.sys_not_found_404_body);
        bindPrimary(getContext().getString(R.string.action_back), onGoBack);
        binding.btnStateSecondary.setVisibility(View.GONE);
    }

    private void prepareBodyState(String glyph, int bgColorRes, int fgColorRes) {
        cancelMaintenanceTimer();
        setVisibility(View.VISIBLE);
        binding.layoutStateLoading.setVisibility(View.GONE);
        binding.layoutStateBody.setVisibility(View.VISIBLE);
        binding.cardStateRequestId.setVisibility(View.GONE);
        binding.cardStateBadge.setCardBackgroundColor(
                ContextCompat.getColor(getContext(), bgColorRes));
        binding.tvStateBadgeGlyph.setTextColor(
                ContextCompat.getColor(getContext(), fgColorRes));
        binding.tvStateBadgeGlyph.setText(glyph);
    }

    private void bindPrimary(@NonNull String label, @Nullable Runnable action) {
        binding.btnStatePrimary.setVisibility(View.VISIBLE);
        binding.btnStatePrimary.setEnabled(true);
        binding.btnStatePrimary.setText(label);
        binding.btnStatePrimary.setOnClickListener(v -> {
            if (action != null) {
                action.run();
            }
        });
    }

    private void copyRequestId(@NonNull String requestId) {
        ClipboardManager clipboard =
                (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("X-Request-Id", requestId));
            Toast.makeText(getContext(), R.string.sys_error_copied_toast, Toast.LENGTH_SHORT).show();
        }
    }

    private void cancelMaintenanceTimer() {
        if (maintenanceTimer != null) {
            maintenanceTimer.cancel();
            maintenanceTimer = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelMaintenanceTimer();
        super.onDetachedFromWindow();
    }
}
