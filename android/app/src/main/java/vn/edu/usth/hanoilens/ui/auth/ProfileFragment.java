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
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.Locale;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.UserProfileDto;
import vn.edu.usth.hanoilens.databinding.FragmentProfileBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.AuthViewModel;

/**
 * Profile tab fragment exposing sign-in / registration entry points and authenticated session state (T12).
 */
public class ProfileFragment extends BaseFragment<FragmentProfileBinding> {

    private AuthViewModel viewModel;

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

        getBinding().btnProfileRefresh.setOnClickListener(v -> viewModel.loadProfile());

        getBinding().btnProfileLogout.setOnClickListener(v -> showLogoutConfirmation());

        observeViewModel();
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

        viewModel.getLogoutSuccess().observe(getViewLifecycleOwner(), event -> {
            if (getView() == null) return;
            if (event != null && Boolean.TRUE.equals(event.getContentIfNotHandled())) {
                renderGuestState();
            }
        });
    }

    private void renderGuestState() {
        if (getView() == null) return;
        getBinding().cardGuestState.setVisibility(View.VISIBLE);
        getBinding().cardAuthenticatedState.setVisibility(View.GONE);
        getBinding().cardProfileError.setVisibility(View.GONE);
    }

    private void renderAuthenticatedState(@NonNull UserProfileDto profile) {
        if (getView() == null) return;
        getBinding().cardGuestState.setVisibility(View.GONE);
        getBinding().cardAuthenticatedState.setVisibility(View.VISIBLE);

        String displayName = profile.getDisplayName() == null || profile.getDisplayName().trim().isEmpty()
                ? getString(R.string.app_name)
                : profile.getDisplayName().trim();
        getBinding().tvUserDisplayName.setText(displayName);
        getBinding().tvUserEmail.setText(profile.getEmail() == null ? "" : profile.getEmail());
        getBinding().tvAvatarInitial.setText(displayName.substring(0, 1).toUpperCase(Locale.ROOT));

        String precision = profile.getDefaultLocationPrecision() == null
                ? "DESTINATION"
                : profile.getDefaultLocationPrecision();
        getBinding().tvUserLocationPrecision.setText(
                getString(R.string.profile_location_precision_format, precision));
        getBinding().tvUserAutoAlbum.setText(getString(
                profile.isAutoJourneyAlbum()
                        ? R.string.profile_auto_album_on
                        : R.string.profile_auto_album_off));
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
