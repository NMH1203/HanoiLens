package vn.edu.usth.hanoilens.ui.explore;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.FragmentHeritageExploreBinding;
import vn.edu.usth.hanoilens.ui.ai.HistoricalRagChatFragment;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.camera.CameraCaptureFragment;
import vn.edu.usth.hanoilens.ui.map.VisitMapFragment;
import vn.edu.usth.hanoilens.util.ConsumableEvent;
import vn.edu.usth.hanoilens.viewmodel.VisitViewModel;

/**
 * P18-P25 shell (template T9): on-site heritage page with its own 5-tab bar (Thông tin · Bản đồ · Camera ·
 * Địa điểm · Hỏi AI) instead of the bottom nav. Owns the {@link VisitViewModel} shared by the tabs and the
 * pause (P26) / finish (P27) confirmations. Back = pause, as in the flow.
 */
public class HeritageExploreFragment extends BaseFragment<FragmentHeritageExploreBinding> {

    private static final String STATE_TAB = "tab";
    public static final int TAB_INFO = 0;
    public static final int TAB_MAP = 1;
    public static final int TAB_CAMERA = 2;
    public static final int TAB_LANDMARKS = 3;
    public static final int TAB_AI = 4;

    private VisitViewModel viewModel;
    private int selectedTab = TAB_MAP;       // a resumed or newly unlocked visit lands on the visit map (flow rule)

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
        }

        setupTabs();
        observe();
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),
                new OnBackPressedCallback(true) {
                    @Override
                    public void handleOnBackPressed() {
                        showPauseDialog();
                    }
                });
        viewModel.load();
    }

    private void setupTabs() {
        int[] titles = {R.string.heritage_explore_tab_info, R.string.heritage_explore_tab_map, R.string.heritage_explore_tab_camera,
                R.string.heritage_explore_tab_landmarks, R.string.heritage_explore_tab_ai};
        TabLayout tabs = getBinding().tabHeritage;
        for (int title : titles) {
            tabs.addTab(tabs.newTab().setText(title));
        }
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                selectedTab = tab.getPosition();
                showTab(selectedTab);
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });
        TabLayout.Tab initial = tabs.getTabAt(selectedTab);
        if (initial != null) {
            initial.select();
        }
        showTab(selectedTab);
    }

    private void showTab(int position) {
        Fragment fragment;
        switch (position) {
            case 0:
                fragment = new HeritageInfoFragment();
                break;
            case 1:
                fragment = new VisitMapFragment();
                break;
            case 2:
                fragment = new CameraCaptureFragment();       // real camera arrives with the camera tasks
                break;
            case 3:
                fragment = new HeritageLandmarksFragment();
                break;
            default:
                fragment = HistoricalRagChatFragment.newEmbeddedInstance();
                break;
        }
        getChildFragmentManager().beginTransaction()
                .replace(R.id.container_heritage_tab, fragment)
                .commit();
    }

    public void selectTab(int position) {
        if (getView() == null) return;
        TabLayout.Tab tab = getBinding().tabHeritage.getTabAt(position);
        if (tab != null) {
            tab.select();
        }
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
            if (target == null) {
                return;
            }
            if (target.startsWith(VisitViewModel.NAV_ENDED_PREFIX)) {
                openTripEnded(target.substring(VisitViewModel.NAV_ENDED_PREFIX.length()));
            } else if (VisitViewModel.NAV_HOME.equals(target)) {
                NavHostFragment.findNavController(this).popBackStack(R.id.nav_explore, false);
            }
        });
    }

    /** P31: the summary of the trip that just ended; the trip page cannot be reached again with Back. */
    private void openTripEnded(String visitId) {
        try {
            Bundle args = new Bundle();
            args.putString("visitId", visitId);
            NavOptions options = new NavOptions.Builder().setPopUpTo(R.id.nav_explore, false).build();
            NavHostFragment.findNavController(this).navigate(R.id.nav_trip_ended, args, options);
        } catch (IllegalArgumentException destinationMissing) {
            NavHostFragment.findNavController(this).popBackStack(R.id.nav_explore, false);   // graph without P31: go home
        }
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

    /** P27: confirm finishing. The stamp collection and summary pages (P28-P31) belong to later tasks. */
    public void showEndDialog() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.visit_flow_finish_title)
                .setMessage(R.string.visit_flow_finish_message)
                .setPositiveButton(R.string.visit_flow_finish, (dialog, which) -> viewModel.end())
                .setNegativeButton(R.string.visit_flow_cancel, null)
                .show();
    }

    @Override
    public void onStart() {
        super.onStart();
        setBottomNavVisible(false);          // the heritage tab bar replaces the bottom nav (UI_DESIGN §11.2)
    }

    @Override
    public void onStop() {
        setBottomNavVisible(true);
        super.onStop();
    }

    private void setBottomNavVisible(boolean visible) {
        int navId = getResources().getIdentifier("card_bottom_nav", "id", requireContext().getPackageName());
        View nav = navId == 0 ? null : requireActivity().findViewById(navId);
        if (nav != null) {
            nav.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_TAB, selectedTab);
    }
}
