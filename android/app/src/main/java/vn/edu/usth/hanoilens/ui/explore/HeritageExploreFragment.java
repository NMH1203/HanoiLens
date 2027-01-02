package vn.edu.usth.hanoilens.ui.explore;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.SavedStateHandle;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavBackStackEntry;
import androidx.navigation.fragment.NavHostFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.FragmentHeritageExploreBinding;
import vn.edu.usth.hanoilens.databinding.ItemBottomNavBinding;
import vn.edu.usth.hanoilens.ui.ai.HistoricalRagChatFragment;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.camera.CameraCaptureFragment;
import vn.edu.usth.hanoilens.ui.map.VisitMapFragment;
import vn.edu.usth.hanoilens.util.ConsumableEvent;
import vn.edu.usth.hanoilens.viewmodel.VisitViewModel;

/**
 * P18-P25 shell (template T9): on-site heritage page with its own 5-tab floating pill bar
 * (Thông tin · Bản đồ · Camera · Địa điểm · Hỏi AI) matching the Home bottom bar style.
 * Owns the {@link VisitViewModel} shared by the tabs and the pause (P26) / finish (P27) confirmations.
 */
public class HeritageExploreFragment extends BaseFragment<FragmentHeritageExploreBinding> {

    private static final String STATE_TAB = "tab";
    public static final String ARG_INITIAL_TAB = "initialTab";
    public static final String ARG_FOCUS_LANDMARK_ID = "focusLandmarkId";
    public static final String ARG_FOCUS_LANDMARK_NAME = "focusLandmarkName";
    public static final String KEY_PENDING_TAB = "pendingTab";
    public static final String KEY_PENDING_FOCUS_LANDMARK_ID = "pendingFocusLandmarkId";
    public static final String KEY_PENDING_FOCUS_LANDMARK_NAME = "pendingFocusLandmarkName";
    public static final int TAB_INFO = 0;
    public static final int TAB_MAP = 1;
    public static final int TAB_CAMERA = 2;
    public static final int TAB_LANDMARKS = 3;
    public static final int TAB_AI = 4;

    private static final int[] TAB_TITLES = {
            R.string.heritage_explore_tab_info,
            R.string.heritage_explore_tab_map,
            R.string.heritage_explore_tab_camera,
            R.string.heritage_explore_tab_landmarks,
            R.string.heritage_explore_tab_ai
    };

    private static final int[] TAB_ICONS = {
            R.drawable.ic_info,
            R.drawable.ic_nav_map,
            R.drawable.ic_nav_camera,
            R.drawable.ic_location_on,
            R.drawable.ic_ai_sparkle
    };

    private VisitViewModel viewModel;
    private ItemBottomNavBinding[] navItems;
    private int selectedTab = TAB_MAP;       // a resumed or newly unlocked visit lands on the visit map (flow rule)
    @Nullable private String pendingAiFocusLandmarkId;
    @Nullable private String pendingAiFocusLandmarkName;

    @Override
    protected FragmentHeritageExploreBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentHeritageExploreBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(VisitViewModel.class);
        if (savedInstanceState != null) {
            selectedTab = savedInstanceState.getInt(STATE_TAB, TAB_MAP);
        } else {
            Bundle args = getArguments();
            if (args != null) {
                int initialTab = args.getInt(ARG_INITIAL_TAB, -1);
                if (initialTab >= 0 && initialTab < TAB_TITLES.length) {
                    selectedTab = initialTab;
                }
                String focusId = args.getString(ARG_FOCUS_LANDMARK_ID, null);
                if (focusId != null && !focusId.trim().isEmpty()) {
                    pendingAiFocusLandmarkId = focusId.trim();
                    pendingAiFocusLandmarkName = args.getString(ARG_FOCUS_LANDMARK_NAME, "");
                }
            }
        }

        // Consume one-shot tab/landmark focus handed back from P24 LandmarkInfoFragment.
        NavBackStackEntry currentEntry = NavHostFragment.findNavController(this).getCurrentBackStackEntry();
        if (currentEntry != null) {
            SavedStateHandle handle = currentEntry.getSavedStateHandle();
            Integer pendingTab = handle.remove(KEY_PENDING_TAB);
            if (pendingTab != null && pendingTab >= 0 && pendingTab < TAB_TITLES.length) {
                selectedTab = pendingTab;
            }
            String focusId = handle.remove(KEY_PENDING_FOCUS_LANDMARK_ID);
            String focusName = handle.remove(KEY_PENDING_FOCUS_LANDMARK_NAME);
            if (focusId != null && !focusId.trim().isEmpty()) {
                pendingAiFocusLandmarkId = focusId.trim();
                pendingAiFocusLandmarkName = focusName == null ? "" : focusName.trim();
            }
        }

        // Keep the floating pill bar above the system navigation bar, matching MainActivity.
        ViewCompat.setOnApplyWindowInsetsListener(getBinding().cardHeritageBottomNav, (pill, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) pill.getLayoutParams();
            int baseMargin = (int) (16 * getResources().getDisplayMetrics().density);
            lp.bottomMargin = baseMargin + insets.bottom;
            pill.setLayoutParams(lp);
            return windowInsets;
        });

        setupTabs();
        observe();
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),
                new OnBackPressedCallback(true) {
                    @Override
                    public void handleOnBackPressed() {
                        showPauseDialog();
                    }
                });
        // Reload visit state on every view creation so landmarks unlocked via P17/P23/P24 reflect immediately in P18/P19/P20.
        viewModel.reload();
    }

    private void setupTabs() {
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        navItems = new ItemBottomNavBinding[TAB_TITLES.length];
        getBinding().heritageBottomNavContainer.removeAllViews();

        for (int i = 0; i < TAB_TITLES.length; i++) {
            final int position = i;
            ItemBottomNavBinding item = ItemBottomNavBinding.inflate(
                    inflater, getBinding().heritageBottomNavContainer, false);
            item.tvNavItemLabel.setText(TAB_TITLES[i]);
            item.ivNavItemIcon.setImageResource(TAB_ICONS[i]);
            item.layoutNavItemRoot.setOnClickListener(v -> {
                if (selectedTab != position) {
                    selectTab(position);
                }
            });
            navItems[i] = item;
            getBinding().heritageBottomNavContainer.addView(item.getRoot());
        }

        updateTabStyles();
        showTab(selectedTab);
    }

    private void updateTabStyles() {
        if (navItems == null || !isAdded()) {
            return;
        }
        for (int i = 0; i < navItems.length; i++) {
            boolean selected = (i == selectedTab);
            ItemBottomNavBinding item = navItems[i];
            item.layoutNavItemRoot.setSelected(selected);
            item.containerNavIconCircle.setBackground(circleBackground(selected));
            ImageViewCompat.setImageTintList(item.ivNavItemIcon, ContextCompat.getColorStateList(
                    requireContext(), selected ? R.color.nav_active_icon : R.color.nav_inactive_icon));
            item.tvNavItemLabel.setTextColor(ContextCompat.getColor(requireContext(),
                    selected ? R.color.nav_active_coral : R.color.nav_inactive_text));
            item.tvNavItemLabel.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            String label = getString(TAB_TITLES[i]);
            item.layoutNavItemRoot.setContentDescription(selected
                    ? getString(R.string.nav_selected_accessibility, label) : label);
        }
    }

    @NonNull
    private GradientDrawable circleBackground(boolean selected) {
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(ContextCompat.getColor(requireContext(),
                selected ? R.color.nav_active_coral : R.color.nav_inactive_icon_bg));
        return background;
    }

    private void showTab(int position) {
        Fragment fragment;
        switch (position) {
            case TAB_INFO:
                fragment = new HeritageInfoFragment();
                break;
            case TAB_MAP:
                fragment = new VisitMapFragment();
                break;
            case TAB_CAMERA:
                fragment = new CameraCaptureFragment();
                break;
            case TAB_LANDMARKS:
                fragment = new HeritageLandmarksFragment();
                break;
            default:
                fragment = HistoricalRagChatFragment.newEmbeddedInstance(
                        pendingAiFocusLandmarkId, pendingAiFocusLandmarkName);
                pendingAiFocusLandmarkId = null;
                pendingAiFocusLandmarkName = null;
                break;
        }
        getChildFragmentManager().beginTransaction()
                .replace(R.id.container_heritage_tab, fragment)
                .commit();
    }

    public void selectTab(int position) {
        if (getView() == null || position < 0 || position >= TAB_TITLES.length) {
            return;
        }
        selectedTab = position;
        updateTabStyles();
        showTab(position);
    }

    private void observe() {
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading ->
                getBinding().progressHeritageLoading.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE));
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
            getBinding().tvHeritageError.setText(error);
            getBinding().tvHeritageError.setVisibility(error == null || error.isEmpty() ? View.GONE : View.VISIBLE);
        });
        viewModel.getNavigation().observe(getViewLifecycleOwner(), (ConsumableEvent<String> event) -> {
            String target = event == null ? null : event.getContentIfNotHandled();
            if (VisitViewModel.NAV_HOME.equals(target)) {
                NavHostFragment.findNavController(this).popBackStack(R.id.nav_explore, false);
            }
        });
    }

    /** P26: "Tạm dừng chuyến ở {di sản}? Tiến độ được lưu, bạn tiếp tục từ trang chủ." */
    public void showPauseDialog() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.visit_flow_pause_title)
                .setMessage(R.string.visit_flow_pause_message)
                .setPositiveButton(R.string.visit_flow_pause, (dialog, which) -> viewModel.pause())
                .setNegativeButton(R.string.visit_flow_cancel, null)
                .show();
    }

    /** P27: confirm finishing. */
    public void showEndDialog() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.visit_flow_finish_title)
                .setMessage(R.string.visit_flow_finish_message)
                .setPositiveButton(R.string.visit_flow_finish, (dialog, which) -> viewModel.end())
                .setNegativeButton(R.string.visit_flow_cancel, null)
                .show();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_TAB, selectedTab);
    }
}
