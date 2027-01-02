package vn.edu.usth.hanoilens;

import android.graphics.Typeface;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.view.menu.MenuBuilder;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.navigation.NavController;
import androidx.navigation.NavDestination;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import vn.edu.usth.hanoilens.data.local.SessionEvents;
import vn.edu.usth.hanoilens.location.ArrivalEvents;
import vn.edu.usth.hanoilens.location.ArrivalProcessor;
import vn.edu.usth.hanoilens.location.GeofenceManager;
import vn.edu.usth.hanoilens.location.UnlockResult;
import vn.edu.usth.hanoilens.ui.auth.LoginActivity;
import vn.edu.usth.hanoilens.ui.common.SessionExpiredDialogHelper;
import vn.edu.usth.hanoilens.databinding.ActivityMainBinding;
import vn.edu.usth.hanoilens.databinding.ItemBottomNavBinding;

public class MainActivity extends AppCompatActivity {

    public static final String EXTRA_INITIAL_NAV_ID =
            "vn.edu.usth.hanoilens.extra.INITIAL_NAV_ID";

    private ActivityMainBinding binding;
    private ItemBottomNavBinding[] navItems;
    private Menu navMenu;
    private NavController navController;
    /** The unlock already shown, so a notification tap and the in-app event never open P17 twice. */
    private String lastShownVisitId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Handle window insets so floating bottom nav card stays above system navigation bar
        ViewCompat.setOnApplyWindowInsetsListener(binding.cardBottomNav, (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
            int baseMargin = (int) (20 * getResources().getDisplayMetrics().density);
            lp.bottomMargin = baseMargin + insets.bottom;
            view.setLayoutParams(lp);
            return windowInsets;
        });

        NavHostFragment navHostFragment = (NavHostFragment) getSupportFragmentManager()
                .findFragmentById(R.id.nav_host_fragment);
        if (navHostFragment != null) {
            navController = navHostFragment.getNavController();
            createBottomNavigation(navController);
            navController.addOnDestinationChangedListener((controller, destination, arguments) ->
                    updateSelectedDestination(destination));
            observeArrivalEvents();
            observeSessionEvents();
            handleInitialDestinationIntent(getIntent());
            handleUnlockIntent(getIntent());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleUnlockIntent(intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // "Kiểm tra khu vực khi app mở": covers users who allowed location only while using the app, and retries
        // an unlock that could not finish earlier (offline). Reads one fix, uses it in memory, keeps nothing.
        if (GeofenceManager.getInstance(this).getActive() != null) {
            ArrivalProcessor.getInstance(this).processFromDevice(this, null);
        }
    }

    private void observeSessionEvents() {
        SessionEvents.get().getSessionExpired().observe(this, event -> {
            if (event == null || !Boolean.TRUE.equals(event.getContentIfNotHandled())) {
                return;
            }
            SessionExpiredDialogHelper.showBlockingDialog(this, () ->
                    startActivity(LoginActivity.newIntent(this, true)));
        });
    }

    private void handleInitialDestinationIntent(Intent intent) {
        if (intent == null || navController == null) return;
        int navId = intent.getIntExtra(EXTRA_INITIAL_NAV_ID, 0);
        if (navId != 0) {
            intent.removeExtra(EXTRA_INITIAL_NAV_ID);
            navController.navigate(navId);
        }
    }

    /** P17 opens by itself when the arrival pipeline unlocks a heritage; B1 asks when another visit is running. */
    private void observeArrivalEvents() {
        ArrivalEvents.get().getUnlocked().observe(this, result -> {
            if (result != null) {
                showUnlocked(result);
            }
        });
        ArrivalEvents.get().getActiveVisitConflict().observe(this, destinationName -> {
            if (destinationName == null) {
                return;
            }
            ArrivalEvents.get().consumeActiveVisitConflict();
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.arrival_active_visit_title)
                    .setMessage(getString(R.string.arrival_active_visit_body, destinationName))
                    .setPositiveButton(R.string.action_ok, null)
                    .show();
        });
    }

    /** Opened from the "Đã mở khóa" notification (the process may have been recreated since the unlock). */
    private void handleUnlockIntent(Intent intent) {
        UnlockResult result = UnlockResult.fromIntent(intent);
        if (result != null) {
            showUnlocked(result);
            intent.removeExtra(UnlockResult.ARG_VISIT_ID);
        }
    }

    private void showUnlocked(@NonNull UnlockResult result) {
        ArrivalEvents.get().consumeUnlocked(result.getVisitId());
        if (navController == null || result.getVisitId().equals(lastShownVisitId)) {
            return;
        }
        lastShownVisitId = result.getVisitId();
        navController.navigate(R.id.action_global_unlocked, result.toBundle());
    }

    private void createBottomNavigation(@NonNull NavController navController) {
        navMenu = new MenuBuilder(this);
        getMenuInflater().inflate(R.menu.bottom_nav_menu, navMenu);
        navItems = new ItemBottomNavBinding[navMenu.size()];
        LayoutInflater inflater = LayoutInflater.from(this);

        for (int i = 0; i < navMenu.size(); i++) {
            MenuItem menuItem = navMenu.getItem(i);
            final int destinationId = menuItem.getItemId();
            ItemBottomNavBinding item = ItemBottomNavBinding.inflate(
                    inflater, binding.bottomNavContainer, false);
            item.layoutNavItemRoot.setId(destinationId);
            item.tvNavItemLabel.setText(menuItem.getTitle());
            item.ivNavItemIcon.setImageDrawable(menuItem.getIcon());
            item.layoutNavItemRoot.setOnClickListener(view -> {
                if (navController.getCurrentDestination() != null
                        && navController.getCurrentDestination().getId() != destinationId) {
                    int startDestinationId = navController.getGraph().getStartDestinationId();
                    NavOptions options = new NavOptions.Builder()
                            .setLaunchSingleTop(true)
                            .setRestoreState(true)
                            .setPopUpTo(startDestinationId, false, true)
                            .build();
                    navController.navigate(destinationId, null, options);
                }
            });
            navItems[i] = item;
            binding.bottomNavContainer.addView(item.getRoot());
        }
    }

    /** Screens reached from Explore keep the Explore tab highlighted. */
    private int tabIdFor(@NonNull NavDestination destination) {
        int id = destination.getId();
        if (id == R.id.nav_search || id == R.id.nav_heritage_list
                || id == R.id.nav_heritage_preview || id == R.id.nav_ai_chat || id == R.id.nav_unlocked
                || id == R.id.nav_landmark_recognition || id == R.id.nav_landmark_info) {
            return R.id.nav_explore;
        }
        if (id == R.id.nav_stamps || id == R.id.nav_privacy || id == R.id.nav_settings) {
            return R.id.nav_profile;
        }
        if (id == R.id.nav_photo_viewer || id == R.id.nav_photo_edit || id == R.id.nav_photo_export) {
            return R.id.nav_album;
        }
        return id;
    }

    /** Detail screens (heritage preview, on-site heritage shell, AI chat, landmark recognition/info, unlocked heritage, privacy/settings forms, event detail/memory, journal/album detail & creation, camera) have their own top/bottom bar instead of the tab pill. */
    private boolean hidesBottomNav(@NonNull NavDestination destination) {
        int id = destination.getId();
        return id == R.id.nav_search || id == R.id.nav_heritage_preview || id == R.id.nav_heritage_explore
                || id == R.id.nav_ai_chat || id == R.id.nav_unlocked
                || id == R.id.nav_stamps || id == R.id.nav_privacy || id == R.id.nav_settings
                || id == R.id.nav_landmark_recognition || id == R.id.nav_landmark_info
                || id == R.id.nav_camera
                || id == R.id.nav_event_detail || id == R.id.nav_event_memory
                || id == R.id.nav_visit_detail || id == R.id.nav_create_album
                || id == R.id.nav_album_detail || id == R.id.nav_auto_album
                || id == R.id.nav_photo_viewer || id == R.id.nav_photo_edit || id == R.id.nav_photo_export;
    }

    private void updateSelectedDestination(@NonNull NavDestination destination) {
        if (navItems == null) return;
        binding.cardBottomNav.setVisibility(hidesBottomNav(destination) ? View.GONE : View.VISIBLE);
        int selectedTabId = tabIdFor(destination);

        for (int i = 0; i < navMenu.size(); i++) {
            MenuItem menuItem = navMenu.getItem(i);
            boolean selected = selectedTabId == menuItem.getItemId();
            ItemBottomNavBinding item = navItems[i];
            item.layoutNavItemRoot.setSelected(selected);
            item.containerNavIconCircle.setBackground(circleBackground(selected));
            ImageViewCompat.setImageTintList(item.ivNavItemIcon, ContextCompat.getColorStateList(
                    this, selected ? R.color.nav_active_icon : R.color.nav_inactive_icon));
            item.tvNavItemLabel.setTextColor(ContextCompat.getColor(this,
                    selected ? R.color.nav_active_coral : R.color.nav_inactive_text));
            item.tvNavItemLabel.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            String label = menuItem.getTitle().toString();
            item.layoutNavItemRoot.setContentDescription(selected
                    ? getString(R.string.nav_selected_accessibility, label) : label);
        }
    }

    @NonNull
    private GradientDrawable circleBackground(boolean selected) {
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(ContextCompat.getColor(this,
                selected ? R.color.nav_active_coral : R.color.nav_inactive_icon_bg));
        return background;
    }
}
