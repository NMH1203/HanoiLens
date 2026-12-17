package vn.edu.usth.hanoilens.ui.auth;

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
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.UserProfileDto;
import vn.edu.usth.hanoilens.databinding.FragmentPrivacyBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper.PermissionKind;
import vn.edu.usth.hanoilens.viewmodel.AuthViewModel;

/**
 * P42 Privacy Settings screen (UI_DESIGN §11.4 F / T54).
 *
 * <p>Controls 5-level {@code defaultLocationPrecision} ({@code NONE | DESTINATION | DISTRICT | APPROXIMATE | EXACT}),
 * {@code autoJourneyAlbum} toggle persisted via {@code PATCH /v1/me}, and system Location/Camera
 * permission rationales (P44) + "Mở cài đặt".
 */
public class PrivacyFragment extends BaseFragment<FragmentPrivacyBinding> {

    private AuthViewModel viewModel;

    private final ActivityResultLauncher<String> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted ->
                    refreshSystemPermissionStatuses());

    @Override
    protected FragmentPrivacyBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentPrivacyBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(AuthViewModel.class);

        getBinding().includePrivacyTopBar.getRoot().setTitle(R.string.privacy_title);
        getBinding().includePrivacyTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        getBinding().btnPrivacySave.setOnClickListener(v -> savePreferences());

        getBinding().btnPermLocationRequest.setOnClickListener(v ->
                PermissionRationaleHelper.showRationale(
                        requireActivity(),
                        PermissionKind.LOCATION_FOREGROUND,
                        perm -> permissionLauncher.launch(perm)));

        getBinding().btnPermOpenSettings.setOnClickListener(v ->
                PermissionRationaleHelper.openAppSettings(requireContext()));

        getBinding().btnPermCameraRequest.setOnClickListener(v ->
                PermissionRationaleHelper.showRationale(
                        requireActivity(),
                        PermissionKind.CAMERA,
                        perm -> permissionLauncher.launch(perm)));

        getBinding().btnPermCameraSettings.setOnClickListener(v ->
                PermissionRationaleHelper.openAppSettings(requireContext()));

        observeViewModel();
        if (viewModel.hasSession()) {
            viewModel.loadProfile();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshSystemPermissionStatuses();
    }

    private void observeViewModel() {
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading -> {
            if (getView() == null) return;
            boolean busy = Boolean.TRUE.equals(loading);
            getBinding().progressPrivacy.setVisibility(busy ? View.VISIBLE : View.GONE);
            getBinding().btnPrivacySave.setEnabled(!busy && viewModel.hasSession());
        });

        viewModel.getCurrentProfile().observe(getViewLifecycleOwner(), this::bindProfile);

        viewModel.getProfileSaved().observe(getViewLifecycleOwner(), event -> {
            if (getView() == null || event == null) return;
            if (Boolean.TRUE.equals(event.getContentIfNotHandled())) {
                Snackbar.make(getBinding().getRoot(),
                        R.string.privacy_saved_toast, Snackbar.LENGTH_SHORT).show();
            }
        });

        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), msg -> {
            if (getView() == null || msg == null || msg.isEmpty()) return;
            Snackbar.make(getBinding().getRoot(), msg, Snackbar.LENGTH_LONG).show();
        });
    }

    private void bindProfile(@Nullable UserProfileDto profile) {
        if (profile == null || getView() == null) return;
        String prec = profile.getDefaultLocationPrecision();
        if ("NONE".equals(prec)) {
            getBinding().rbPrecNone.setChecked(true);
        } else if ("DISTRICT".equals(prec)) {
            getBinding().rbPrecDistrict.setChecked(true);
        } else if ("APPROXIMATE".equals(prec)) {
            getBinding().rbPrecApproximate.setChecked(true);
        } else if ("EXACT".equals(prec)) {
            getBinding().rbPrecExact.setChecked(true);
        } else {
            getBinding().rbPrecDestination.setChecked(true);
        }
        getBinding().switchAutoJourneyAlbum.setChecked(profile.isAutoJourneyAlbum());
    }

    private void savePreferences() {
        String selectedPrecision = selectedLocationPrecision();
        boolean autoAlbum = getBinding().switchAutoJourneyAlbum.isChecked();
        viewModel.updateProfilePreferences(null, null, selectedPrecision, autoAlbum);
    }

    @NonNull
    private String selectedLocationPrecision() {
        int checkedId = getBinding().rgLocationPrecision.getCheckedRadioButtonId();
        if (checkedId == R.id.rb_prec_none) return "NONE";
        if (checkedId == R.id.rb_prec_district) return "DISTRICT";
        if (checkedId == R.id.rb_prec_approximate) return "APPROXIMATE";
        if (checkedId == R.id.rb_prec_exact) return "EXACT";
        return "DESTINATION";
    }

    private void refreshSystemPermissionStatuses() {
        if (getView() == null) return;
        boolean locGranted = PermissionRationaleHelper.isGranted(
                requireContext(), PermissionKind.LOCATION_FOREGROUND);
        getBinding().tvPermLocationStatus.setText(locGranted
                ? R.string.privacy_perm_granted : R.string.privacy_perm_denied);
        getBinding().btnPermLocationRequest.setVisibility(locGranted ? View.GONE : View.VISIBLE);

        boolean camGranted = PermissionRationaleHelper.isGranted(
                requireContext(), PermissionKind.CAMERA);
        getBinding().tvPermCameraStatus.setText(camGranted
                ? R.string.privacy_perm_granted : R.string.privacy_perm_denied);
        getBinding().btnPermCameraRequest.setVisibility(camGranted ? View.GONE : View.VISIBLE);
    }
}
