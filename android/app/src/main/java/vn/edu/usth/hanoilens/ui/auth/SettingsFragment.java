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
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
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
import vn.edu.usth.hanoilens.util.AppLocaleManager;
import vn.edu.usth.hanoilens.util.ThemeModeManager;
import vn.edu.usth.hanoilens.viewmodel.AuthViewModel;

/**
 * P43 Application Settings screen (Figma v3 2120:1744 / UI_DESIGN §11.4 F / BRIEF §7).
 *
 * <p>Flat list for Language, Theme, Notifications, Terms &amp; Privacy Policy, App Version,
 * and a debug-only warning container with a switch for {@link LocationSimulator}.
 */
public class SettingsFragment extends BaseFragment<FragmentSettingsBinding> {

    private static final String KEY_NOTIFICATIONS_ENABLED = "arrival_notifications_enabled";

    private AuthViewModel viewModel;
    private String currentLocale = AppLocaleManager.VI;
    private boolean suppressDebugCallback = false;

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

        setupLanguageControls();
        setupThemeControls();
        setupNotificationControls();
        setupTermsRow();
        setupDebugSimulatorControls();

        observeViewModel();
        if (viewModel.hasSession()) {
            viewModel.loadProfile();
        }
    }

    private void setupLanguageControls() {
        currentLocale = AppLocaleManager.getSaved(requireContext());
        renderLanguageLabel(currentLocale);

        getBinding().rowSettingsLanguage.setOnClickListener(v -> {
            String[] labels = {
                    getString(R.string.settings_lang_vi),
                    getString(R.string.settings_lang_en)
            };
            int checked = currentLocale.toLowerCase().startsWith("en") ? 1 : 0;
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.settings_language_heading)
                    .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                        String locale = which == 1 ? AppLocaleManager.EN : AppLocaleManager.VI;
                        dialog.dismiss();
                        if (locale.equals(currentLocale)) {
                            return;
                        }
                        currentLocale = locale;
                        renderLanguageLabel(locale);
                        if (viewModel.hasSession()) {
                            viewModel.updateProfilePreferences(null, locale, null, null);
                        }
                        AppLocaleManager.set(requireContext(), locale);
                    })
                    .show();
        });
    }

    private void setupThemeControls() {
        renderThemeLabel(ThemeModeManager.getSavedThemeMode(requireContext()));

        getBinding().rowSettingsTheme.setOnClickListener(v -> {
            String currentTheme = ThemeModeManager.getSavedThemeMode(requireContext());
            String[] labels = {
                    getString(R.string.settings_theme_system_sub),
                    getString(R.string.sys_theme_light),
                    getString(R.string.sys_theme_dark)
            };
            int checked = 0;
            if (ThemeModeManager.MODE_LIGHT.equals(currentTheme)) {
                checked = 1;
            } else if (ThemeModeManager.MODE_DARK.equals(currentTheme)) {
                checked = 2;
            }
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.settings_theme_heading)
                    .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                        String mode = ThemeModeManager.MODE_SYSTEM;
                        if (which == 1) {
                            mode = ThemeModeManager.MODE_LIGHT;
                        } else if (which == 2) {
                            mode = ThemeModeManager.MODE_DARK;
                        }
                        ThemeModeManager.setThemeMode(requireContext(), mode);
                        renderThemeLabel(mode);
                        dialog.dismiss();
                    })
                    .show();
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

    private void setupTermsRow() {
        getBinding().rowSettingsTerms.setOnClickListener(v ->
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.settings_terms_title)
                        .setMessage(R.string.settings_terms_dialog_body)
                        .setPositiveButton(R.string.action_ok, null)
                        .show());
    }

    private void setupDebugSimulatorControls() {
        if (!BuildConfig.DEBUG || !LocationSimulator.isAvailable(requireContext())) {
            getBinding().cardDebugSimulator.setVisibility(View.GONE);
            return;
        }
        getBinding().cardDebugSimulator.setVisibility(View.VISIBLE);

        getBinding().switchDebugSimulator.setOnCheckedChangeListener((btn, isChecked) -> {
            if (suppressDebugCallback) return;
            if (isChecked) {
                if (GeofenceManager.getInstance(requireContext()).getActive() == null) {
                    suppressDebugCallback = true;
                    btn.setChecked(false);
                    suppressDebugCallback = false;
                    Snackbar.make(getBinding().getRoot(),
                            R.string.settings_debug_no_target, Snackbar.LENGTH_LONG).show();
                    return;
                }
                LocationSimulator.getInstance(requireContext()).start();
                Snackbar.make(getBinding().getRoot(),
                        R.string.settings_debug_started, Snackbar.LENGTH_SHORT).show();
            } else {
                LocationSimulator.getInstance(requireContext()).stop();
                Snackbar.make(getBinding().getRoot(),
                        R.string.settings_debug_stopped, Snackbar.LENGTH_SHORT).show();
            }
        });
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
        if (profile == null || getView() == null) return;
        currentLocale = AppLocaleManager.getSaved(requireContext());
        renderLanguageLabel(currentLocale);
    }

    private void renderLanguageLabel(@NonNull String locale) {
        getBinding().tvSettingsLanguageValue.setText(
                locale.toLowerCase().startsWith("en")
                        ? R.string.settings_lang_en
                        : R.string.settings_lang_vi);
    }

    private void renderThemeLabel(@NonNull String mode) {
        if (ThemeModeManager.MODE_LIGHT.equals(mode)) {
            getBinding().tvSettingsThemeValue.setText(R.string.sys_theme_light);
        } else if (ThemeModeManager.MODE_DARK.equals(mode)) {
            getBinding().tvSettingsThemeValue.setText(R.string.sys_theme_dark);
        } else {
            getBinding().tvSettingsThemeValue.setText(R.string.settings_theme_system_sub);
        }
    }
}
