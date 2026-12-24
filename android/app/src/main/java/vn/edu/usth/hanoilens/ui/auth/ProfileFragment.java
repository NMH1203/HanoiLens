package vn.edu.usth.hanoilens.ui.auth;

import android.app.Activity;
import android.content.Intent;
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
import java.util.Locale;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.local.AppDatabase;
import vn.edu.usth.hanoilens.data.model.UserProfileDto;
import vn.edu.usth.hanoilens.data.repository.AuthRepository;
import vn.edu.usth.hanoilens.databinding.FragmentProfileBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.AuthViewModel;

/**
 * P41 Full Profile screen (Figma v3 2120:1598 / UI_DESIGN §11.4 F):
 * avatar with 2-letter initials, display name, email, 1x4 stat tiles (heritages, landmarks, stamps, photos),
 * flat menu entries to Stamp Collection, Privacy (P42), Settings (P43), and Logout &rarr; Welcome (P02).
 */
public class ProfileFragment extends BaseFragment<FragmentProfileBinding> {

    private AuthViewModel viewModel;
    private AuthRepository.StampStats latestStats = new AuthRepository.StampStats(0, 0, 0);

    private final ActivityResultLauncher<Intent> authLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == Activity.RESULT_OK && viewModel != null) {
                    viewModel.loadProfile();
                }
            });

    @Override
    protected FragmentProfileBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentProfileBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(AuthViewModel.class);

        getBinding().btnProfileLogin.setOnClickListener(v ->
                authLauncher.launch(LoginActivity.newIntent(requireContext(), true)));

        getBinding().btnProfileRegister.setOnClickListener(v ->
                authLauncher.launch(RegisterActivity.newIntent(requireContext(), true)));

        getBinding().cardMenuStamps.setOnClickListener(v -> showStampCollectionSummary());
        getBinding().cardMenuPrivacy.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_privacy));
        getBinding().cardMenuSettings.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_settings));

        getBinding().btnProfileRefresh.setOnClickListener(v -> {
            if (viewModel.hasSession()) {
                viewModel.loadProfile();
            } else {
                authLauncher.launch(LoginActivity.newIntent(requireContext(), true));
            }
        });
        getBinding().btnProfileLogout.setOnClickListener(v -> showLogoutConfirmation());

        updateStampMenuSubtitle(latestStats);
        observeViewModel();
        observeLocalPhotoCount();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (viewModel.hasSession()) {
            viewModel.loadProfile();
        } else {
            renderGuestState();
        }
    }

    private void observeLocalPhotoCount() {
        AppDatabase.getDatabase(requireContext())
                .pendingUploadDao()
                .observeAll()
                .observe(getViewLifecycleOwner(), list -> {
                    if (getView() == null) return;
                    int count = list == null ? 0 : list.size();
                    getBinding().tvStatPhotos.setText(String.valueOf(count));
                });
    }

    private void observeViewModel() {
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading -> {
            if (getView() == null) return;
            boolean busy = Boolean.TRUE.equals(loading);
            getBinding().progressProfile.setVisibility(busy ? View.VISIBLE : View.GONE);
            getBinding().btnProfileRefresh.setEnabled(!busy);
            getBinding().btnProfileLogout.setEnabled(!busy);
        });

        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), msg -> {
            if (getView() == null) return;
            if (msg == null || msg.isEmpty()) {
                getBinding().cardProfileError.setVisibility(View.GONE);
            } else {
                getBinding().tvProfileError.setText(msg);
                getBinding().cardProfileError.setVisibility(View.VISIBLE);
            }
        });

        viewModel.getCurrentProfile().observe(getViewLifecycleOwner(), profile -> {
            if (getView() == null) return;
            if (profile != null) {
                renderAuthenticatedState(profile);
            } else if (!viewModel.hasSession()) {
                renderGuestState();
            }
        });

        viewModel.getStampStats().observe(getViewLifecycleOwner(), stats -> {
            if (getView() == null || stats == null) return;
            latestStats = stats;
            getBinding().tvStatHeritages.setText(String.valueOf(stats.getUnlockedHeritages()));
            getBinding().tvStatLandmarks.setText(String.valueOf(stats.getUnlockedLandmarks()));
            getBinding().tvStatStamps.setText(String.valueOf(stats.getTotalStamps()));
            updateStampMenuSubtitle(stats);
        });

        viewModel.getLogoutSuccess().observe(getViewLifecycleOwner(), event -> {
            if (getView() == null) return;
            if (event != null && Boolean.TRUE.equals(event.getContentIfNotHandled())) {
                Intent welcome = new Intent(requireContext(), WelcomeActivity.class);
                welcome.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(welcome);
            }
        });
    }

    private void updateStampMenuSubtitle(@NonNull AuthRepository.StampStats stats) {
        if (getView() == null) return;
        getBinding().tvMenuStampsSub.setText(getString(
                R.string.profile_menu_stamps_sub_format,
                stats.getTotalStamps(),
                stats.getUnlockedHeritages()));
    }

    private void renderGuestState() {
        if (getView() == null) return;
        getBinding().cardGuestState.setVisibility(View.VISIBLE);
        getBinding().cardAuthenticatedState.setVisibility(View.GONE);
        getBinding().btnProfileLogout.setVisibility(View.GONE);
        getBinding().cardProfileError.setVisibility(View.GONE);
    }

    private void renderAuthenticatedState(@NonNull UserProfileDto profile) {
        if (getView() == null) return;
        getBinding().cardGuestState.setVisibility(View.GONE);
        getBinding().cardAuthenticatedState.setVisibility(View.VISIBLE);
        getBinding().btnProfileLogout.setVisibility(View.VISIBLE);

        String displayName = profile.getDisplayName() == null || profile.getDisplayName().trim().isEmpty()
                ? getString(R.string.app_name)
                : profile.getDisplayName().trim();
        getBinding().tvUserDisplayName.setText(displayName);
        getBinding().tvUserEmail.setText(profile.getEmail() == null ? "" : profile.getEmail());
        getBinding().tvAvatarInitial.setText(extractInitials(displayName));
    }

    @NonNull
    private static String extractInitials(@NonNull String name) {
        String[] parts = name.trim().split("\\s+");
        if (parts.length >= 2) {
            return (parts[0].substring(0, 1) + parts[parts.length - 1].substring(0, 1))
                    .toUpperCase(Locale.ROOT);
        }
        if (parts.length == 1 && !parts[0].isEmpty()) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(Locale.ROOT);
        }
        return "HL";
    }

    private void showStampCollectionSummary() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.profile_menu_stamps)
                .setMessage(getString(
                        R.string.profile_stamps_dialog_body,
                        latestStats.getUnlockedHeritages(),
                        latestStats.getUnlockedLandmarks(),
                        latestStats.getTotalStamps()))
                .setPositiveButton(R.string.action_ok, null)
                .show();
    }

    private void showLogoutConfirmation() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.profile_logout_confirm_title)
                .setMessage(R.string.profile_logout_confirm_body)
                .setNegativeButton(R.string.profile_logout_cancel, null)
                .setPositiveButton(R.string.profile_logout_action, (dialog, which) -> viewModel.logout())
                .show();
    }
}
