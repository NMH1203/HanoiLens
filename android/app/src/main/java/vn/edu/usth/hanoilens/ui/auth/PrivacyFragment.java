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
 * P42 Privacy Settings screen (Figma v3 2120:1676 / UI_DESIGN §11.4 F).
 *
 * <p>Controls 5-level {@code defaultLocationPrecision} ({@code NONE | DESTINATION | DISTRICT | APPROXIMATE | EXACT}),
 * {@code autoJourneyAlbum} toggle auto-persisted via {@code PATCH /v1/me}, and system Location/Camera
 * permission statuses with StatusPill ("Sẵn sàng") or "Mở cài đặt".
 */
public class PrivacyFragment extends BaseFragment<FragmentPrivacyBinding> {

    private AuthViewModel viewModel;
    private String selectedPrecision = "DESTINATION";
    private boolean suppressCallbacks = false;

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
        getBinding().includePrivacyBanner.tvPrivacyBannerText.setText(R.string.privacy_architecture_banner);

        setupPrecisionRows();
        setupSwitch();
        setupPermissionActions();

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

    private void setupPrecisionRows() {
        getBinding().rowPrecNone.setOnClickListener(v -> selectPrecision("NONE", true));
        getBinding().rowPrecDestination.setOnClickListener(v -> selectPrecision("DESTINATION", true));
        getBinding().rowPrecDistrict.setOnClickListener(v -> selectPrecision("DISTRICT", true));
        getBinding().rowPrecApproximate.setOnClickListener(v -> selectPrecision("APPROXIMATE", true));
        getBinding().rowPrecExact.setOnClickListener(v -> selectPrecision("EXACT", true));
    }

    private void setupSwitch() {
        getBinding().switchAutoJourneyAlbum.setOnCheckedChangeListener((btn, isChecked) -> {
            if (suppressCallbacks) return;
            savePreferences();
        });
    }

    private void setupPermissionActions() {
        getBinding().btnPermLocationAction.setOnClickListener(v -> {
            if (PermissionRationaleHelper.isPermanentlyDenied(
                    requireActivity(), PermissionKind.LOCATION_FOREGROUND)) {
                PermissionRationaleHelper.openAppSettings(requireContext());
            } else {
                PermissionRationaleHelper.showRationale(
                        requireActivity(),
                        PermissionKind.LOCATION_FOREGROUND,
                        perm -> permissionLauncher.launch(perm));
            }
        });

        getBinding().btnPermCameraAction.setOnClickListener(v -> {
            if (PermissionRationaleHelper.isPermanentlyDenied(
                    requireActivity(), PermissionKind.CAMERA)) {
                PermissionRationaleHelper.openAppSettings(requireContext());
            } else {
                PermissionRationaleHelper.showRationale(
                        requireActivity(),
                        PermissionKind.CAMERA,
                        perm -> permissionLauncher.launch(perm));
            }
        });
    }

    private void selectPrecision(@NonNull String precision, boolean triggerSave) {
        selectedPrecision = precision;
        getBinding().rbPrecNone.setChecked("NONE".equals(precision));
        getBinding().rbPrecDestination.setChecked("DESTINATION".equals(precision));
        getBinding().rbPrecDistrict.setChecked("DISTRICT".equals(precision));
        getBinding().rbPrecApproximate.setChecked("APPROXIMATE".equals(precision));
        getBinding().rbPrecExact.setChecked("EXACT".equals(precision));
        if (triggerSave && !suppressCallbacks) {
            savePreferences();
        }
    }

    private void observeViewModel() {
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading -> {
            if (getView() == null) return;
            boolean busy = Boolean.TRUE.equals(loading);
            getBinding().progressPrivacy.setVisibility(busy ? View.VISIBLE : View.GONE);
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
        suppressCallbacks = true;
        String prec = profile.getDefaultLocationPrecision();
        if (!"NONE".equals(prec) && !"DISTRICT".equals(prec)
                && !"APPROXIMATE".equals(prec) && !"EXACT".equals(prec)) {
            prec = "DESTINATION";
        }
        selectPrecision(prec, false);
        getBinding().switchAutoJourneyAlbum.setChecked(profile.isAutoJourneyAlbum());
        suppressCallbacks = false;
    }

    private void savePreferences() {
        if (!viewModel.hasSession()) {
            return;
        }
        boolean autoAlbum = getBinding().switchAutoJourneyAlbum.isChecked();
        viewModel.updateProfilePreferences(null, null, selectedPrecision, autoAlbum);
    }

    private void refreshSystemPermissionStatuses() {
        if (getView() == null) return;
        boolean locGranted = PermissionRationaleHelper.isGranted(
                requireContext(), PermissionKind.LOCATION_FOREGROUND);
        getBinding().tvPermLocationStatus.setText(locGranted
                ? R.string.privacy_perm_location_granted : R.string.privacy_perm_denied);
        getBinding().pillPermLocationReady.setVisibility(locGranted ? View.VISIBLE : View.GONE);
        getBinding().btnPermLocationAction.setVisibility(locGranted ? View.GONE : View.VISIBLE);

        boolean camGranted = PermissionRationaleHelper.isGranted(
                requireContext(), PermissionKind.CAMERA);
        getBinding().tvPermCameraStatus.setText(camGranted
                ? R.string.privacy_perm_granted : R.string.privacy_perm_denied);
        getBinding().pillPermCameraReady.setVisibility(camGranted ? View.VISIBLE : View.GONE);
        getBinding().btnPermCameraAction.setVisibility(camGranted ? View.GONE : View.VISIBLE);
    }
}
