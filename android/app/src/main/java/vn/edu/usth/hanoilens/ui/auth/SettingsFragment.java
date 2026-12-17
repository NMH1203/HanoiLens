package vn.edu.usth.hanoilens.ui.auth;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import com.google.android.material.snackbar.Snackbar;
import vn.edu.usth.hanoilens.BuildConfig;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.UserProfileDto;
import vn.edu.usth.hanoilens.databinding.FragmentSettingsBinding;
import vn.edu.usth.hanoilens.location.GeofenceManager;
import vn.edu.usth.hanoilens.location.LocationSimulator;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper.PermissionKind;
import vn.edu.usth.hanoilens.util.ThemeModeManager;
import vn.edu.usth.hanoilens.viewmodel.AuthViewModel;

/**
 * P43 Application Settings screen (UI_DESIGN §11.4 F / BRIEF §7 / T54).
 *
 * <p>Manages Dark Mode ({@link ThemeModeManager}), profile language ({@code PATCH /v1/me}),
 * arrival notification preferences + P44 rationale, app version, and the debug-only
 * {@link LocationSimulator} trigger.
 */
public class SettingsFragment extends BaseFragment<FragmentSettingsBinding> {

    private static final String KEY_NOTIFICATIONS_ENABLED = "arrival_notifications_enabled";
    private static final String KEY_LOCAL_LOCALE = "preferred_locale";

    private AuthViewModel viewModel;
    private boolean suppressRadioCallbacks = false;

    private final ActivityResultLauncher<String> notificationPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (getView() != null) {
                    getBinding().switchNotifications.setChecked(Boolean.TRUE.equals(granted));
                }
            });

    @Override
    protected FragmentSettingsBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentSettingsBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(AuthViewModel.class);

        getBinding().includeSettingsTopBar.getRoot().setTitle(R.string.settings_title);
        getBinding().includeSettingsTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        getBinding().tvSettingsVersion.setText(
                getString(R.string.settings_version_format, BuildConfig.VERSION_NAME));

        setupThemeControls();
        setupLanguageControls();
        setupNotificationControls();
        setupDebugSimulatorControls();

        observeViewModel();
        if (viewModel.hasSession()) {
            viewModel.loadProfile();
        }
    }

    private void setupThemeControls() {
        String currentTheme = ThemeModeManager.getSavedThemeMode(requireContext());
        suppressRadioCallbacks = true;
        if (ThemeModeManager.MODE_LIGHT.equals(currentTheme)) {
            getBinding().rbThemeLight.setChecked(true);
        } else if (ThemeModeManager.MODE_DARK.equals(currentTheme)) {
            getBinding().rbThemeDark.setChecked(true);
        } else {
            getBinding().rbThemeSystem.setChecked(true);
        }
        suppressRadioCallbacks = false;

        getBinding().rgThemeMode.setOnCheckedChangeListener((group, checkedId) -> {
            if (suppressRadioCallbacks) return;
            String mode = ThemeModeManager.MODE_SYSTEM;
            if (checkedId == R.id.rb_theme_light) {
                mode = ThemeModeManager.MODE_LIGHT;
            } else if (checkedId == R.id.rb_theme_dark) {
                mode = ThemeModeManager.MODE_DARK;
            }
            ThemeModeManager.setThemeMode(requireContext(), mode);
        });
    }

    private void setupLanguageControls() {
        SharedPreferences prefs = requireContext()
                .getSharedPreferences(ThemeModeManager.PREFS_NAME, Context.MODE_PRIVATE);
        String savedLocale = prefs.getString(KEY_LOCAL_LOCALE, "vi-VN");
        applyLocaleSelection(savedLocale);

        getBinding().rgLanguage.setOnCheckedChangeListener((group, checkedId) -> {
            if (suppressRadioCallbacks) return;
            String locale = checkedId == R.id.rb_lang_en ? "en-US" : "vi-VN";
            prefs.edit().putString(KEY_LOCAL_LOCALE, locale).apply();
            if (viewModel.hasSession()) {
                viewModel.updateProfilePreferences(null, locale, null, null);
            } else {
                Snackbar.make(getBinding().getRoot(),
                        R.string.settings_lang_saved, Snackbar.LENGTH_SHORT).show();
            }
        });
    }

    private void setupNotificationControls() {
        SharedPreferences prefs = requireContext()
                .getSharedPreferences(ThemeModeManager.PREFS_NAME, Context.MODE_PRIVATE);
        boolean enabledPref = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true);
        boolean permGranted = PermissionRationaleHelper.isGranted(
                requireContext(), PermissionKind.NOTIFICATIONS);
        getBinding().switchNotifications.setChecked(enabledPref && permGranted);

        getBinding().switchNotifications.setOnCheckedChangeListener((btn, isChecked) -> {
            prefs.edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, isChecked).apply();
            if (isChecked && !PermissionRationaleHelper.isGranted(
                    requireContext(), PermissionKind.NOTIFICATIONS)) {
                PermissionRationaleHelper.showRationale(
                        requireActivity(),
                        PermissionKind.NOTIFICATIONS,
                        perm -> notificationPermLauncher.launch(perm));
            }
        });
    }

    private void setupDebugSimulatorControls() {
        if (!BuildConfig.DEBUG || !LocationSimulator.isAvailable(requireContext())) {
            getBinding().cardDebugSimulator.setVisibility(View.GONE);
            return;
        }
        getBinding().cardDebugSimulator.setVisibility(View.VISIBLE);

        getBinding().btnDebugSimStart.setOnClickListener(v -> {
            if (GeofenceManager.getInstance(requireContext()).getActive() == null) {
                Snackbar.make(getBinding().getRoot(),
                        R.string.settings_debug_no_target, Snackbar.LENGTH_LONG).show();
                return;
            }
            LocationSimulator.getInstance(requireContext()).start();
            Snackbar.make(getBinding().getRoot(),
                    R.string.settings_debug_started, Snackbar.LENGTH_SHORT).show();
        });

        getBinding().btnDebugSimStop.setOnClickListener(v ->
                LocationSimulator.getInstance(requireContext()).stop());
    }

    private void observeViewModel() {
        viewModel.getCurrentProfile().observe(getViewLifecycleOwner(), this::bindProfile);
        viewModel.getProfileSaved().observe(getViewLifecycleOwner(), event -> {
            if (getView() == null || event == null) return;
            if (Boolean.TRUE.equals(event.getContentIfNotHandled())) {
                Snackbar.make(getBinding().getRoot(),
                        R.string.settings_lang_saved, Snackbar.LENGTH_SHORT).show();
            }
        });
    }

    private void bindProfile(@Nullable UserProfileDto profile) {
        if (profile == null || getView() == null || profile.getLocale() == null) return;
        applyLocaleSelection(profile.getLocale());
    }

    private void applyLocaleSelection(@NonNull String locale) {
        suppressRadioCallbacks = true;
        if (locale.toLowerCase().startsWith("en")) {
            getBinding().rbLangEn.setChecked(true);
        } else {
            getBinding().rbLangVi.setChecked(true);
        }
        suppressRadioCallbacks = false;
    }
}
