package vn.edu.usth.hanoilens.ui.journal;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.viewpager2.widget.ViewPager2;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.radiobutton.MaterialRadioButton;
import com.google.android.material.snackbar.Snackbar;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.PhotoDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels;
import vn.edu.usth.hanoilens.databinding.FragmentPhotoViewerBinding;
import vn.edu.usth.hanoilens.ui.ai.LandmarkRecognitionFragment;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper.PermissionKind;
import vn.edu.usth.hanoilens.ui.common.RateLimitFeedback;
import vn.edu.usth.hanoilens.viewmodel.PhotoViewerViewModel;
import vn.edu.usth.hanoilens.viewmodel.PhotoViewerViewModel.UiState;

/**
 * P34 Photo Viewer screen (Task T56): swipeable full-screen photo inspection with EXIF-safe
 * download (F10), server-side photo edit entry (P35), Journey Stamp export entry (P39),
 * landmark recognition entry (P23), privacy-level downgrade, and confirmed delete.
 */
public class PhotoViewerFragment extends BaseFragment<FragmentPhotoViewerBinding> {

    public static final String ARG_PHOTO_ID = "photoId";
    public static final String ARG_VISIT_ID = "visitId";
    public static final String ARG_DESTINATION_ID = "destinationId";
    public static final String ARG_DESTINATION_NAME = "destinationName";
    public static final String ARG_DISTRICT_NAME = "districtName";
    public static final String ARG_LANDMARK_NAME = "landmarkName";

    public static final String RESULT_KEY_PHOTO_EDITED = "hanoilens.result.photo_edited";
    public static final String RESULT_EXTRA_PHOTO_ID = "editedPhotoId";

    private static final DateTimeFormatter DISPLAY_TIME =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.forLanguageTag("vi-VN"))
                    .withZone(ZoneId.systemDefault());

    private PhotoViewerViewModel viewModel;
    private PhotoViewerPagerAdapter pagerAdapter;

    private String initialPhotoId = "";
    private String visitId;
    private String destinationId;
    private String destinationName;
    private String districtName;
    private String landmarkName;

    private final ActivityResultLauncher<String> storagePermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    triggerDownload();
                }
            });

    @Override
    protected FragmentPhotoViewerBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentPhotoViewerBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(PhotoViewerViewModel.class);

        Bundle args = getArguments() == null ? new Bundle() : getArguments();
        initialPhotoId = args.getString(ARG_PHOTO_ID, "");
        visitId = args.getString(ARG_VISIT_ID, null);
        destinationId = args.getString(ARG_DESTINATION_ID, null);
        destinationName = args.getString(ARG_DESTINATION_NAME, null);
        districtName = args.getString(ARG_DISTRICT_NAME, null);
        landmarkName = args.getString(ARG_LANDMARK_NAME, null);

        applySystemBarInsets();
        setupPager();
        bindActions();
        observeViewModel();

        // Reload immediately when returning from P35 after saving an edited variant
        getParentFragmentManager().setFragmentResultListener(
                RESULT_KEY_PHOTO_EDITED, getViewLifecycleOwner(), (key, bundle) -> {
                    String editedPhotoId = bundle.getString(RESULT_EXTRA_PHOTO_ID, null);
                    if (editedPhotoId != null && !editedPhotoId.trim().isEmpty()) {
                        viewModel.reloadPhoto(editedPhotoId.trim());
                    } else {
                        viewModel.reloadCurrentPhoto();
                    }
                });

        viewModel.loadIfNeeded(initialPhotoId, visitId);
    }

    private void applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(getBinding().rootPhotoViewer, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(0, bars.top, 0, bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(getBinding().rootPhotoViewer);
    }

    private void setupPager() {
        pagerAdapter = new PhotoViewerPagerAdapter(photoId -> viewModel.refreshExpiredPhotoOnce(photoId));
        getBinding().pagerPhotos.setAdapter(pagerAdapter);
        getBinding().pagerPhotos.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                viewModel.setCurrentIndex(position);
            }
        });
    }

    private void bindActions() {
        getBinding().btnViewerBack.setOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        getBinding().btnViewerDelete.setOnClickListener(v -> showDeleteConfirmDialog());

        getBinding().btnViewerDownload.setOnClickListener(v -> requestStorageAndDownload());

        getBinding().btnViewerEdit.setOnClickListener(v -> openPhotoEditor());

        getBinding().btnViewerExport.setOnClickListener(v -> openPhotoExport());

        getBinding().btnViewerRecognize.setOnClickListener(v -> openLandmarkRecognition());

        // Tapping location precision subtitle allows downgrading photo locationPrivacy (PATCH /v1/photos/{id})
        getBinding().tvViewerSubtitle.setOnClickListener(v -> showPrecisionDowngradeDialog());
    }

    private void observeViewModel() {
        viewModel.getUiState().observe(getViewLifecycleOwner(), state -> {
            if (getView() == null || state == null) return;
            switch (state) {
                case LOADING:
                    getBinding().statePhotoViewer.showLoading();
                    break;
                case READY:
                    getBinding().statePhotoViewer.hideAll();
                    break;
                case NOT_FOUND_404:
                    getBinding().statePhotoViewer.showNotFound404(() ->
                            NavHostFragment.findNavController(this).popBackStack());
                    break;
                case OFFLINE:
                    getBinding().statePhotoViewer.showOfflineNoCache(
                            () -> viewModel.load(initialPhotoId, visitId), null);
                    break;
                case ERROR:
                    getBinding().statePhotoViewer.showServerTimeout(
                            () -> viewModel.load(initialPhotoId, visitId));
                    break;
            }
        });

        viewModel.getPhotos().observe(getViewLifecycleOwner(), list -> {
            if (getView() == null || list == null) return;
            pagerAdapter.submitList(list);
            Integer idx = viewModel.getCurrentIndex().getValue();
            int safeIdx = idx == null ? 0 : Math.min(idx, Math.max(0, list.size() - 1));
            if (getBinding().pagerPhotos.getCurrentItem() != safeIdx && !list.isEmpty()) {
                getBinding().pagerPhotos.setCurrentItem(safeIdx, false);
            }
            renderCurrentPhotoMeta();
        });

        viewModel.getCurrentIndex().observe(getViewLifecycleOwner(), idx -> {
            if (getView() == null || idx == null) return;
            int count = pagerAdapter.getItemCount();
            if (count > 0) {
                int safeIdx = Math.max(0, Math.min(idx, count - 1));
                if (getBinding().pagerPhotos.getCurrentItem() != safeIdx) {
                    getBinding().pagerPhotos.setCurrentItem(safeIdx, false);
                }
            }
            renderCurrentPhotoMeta();
        });

        viewModel.getBusyAction().observe(getViewLifecycleOwner(), busy -> {
            if (getView() == null) return;
            boolean isBusy = Boolean.TRUE.equals(busy);
            getBinding().progressViewerBusy.setVisibility(isBusy ? View.VISIBLE : View.GONE);
            getBinding().btnViewerDownload.setEnabled(!isBusy);
            getBinding().btnViewerDelete.setEnabled(!isBusy);
        });

        viewModel.getToastEvent().observe(getViewLifecycleOwner(), msg -> {
            if (msg != null && isAdded()) {
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
                viewModel.consumeToastEvent();
            }
        });

        viewModel.getDeletedAndCloseEvent().observe(getViewLifecycleOwner(), close -> {
            if (Boolean.TRUE.equals(close) && isAdded()) {
                NavHostFragment.findNavController(this).popBackStack();
            }
        });

        viewModel.getLastError().observe(getViewLifecycleOwner(), error -> {
            if (error == null || getView() == null) return;
            viewModel.consumeLastError();
            if (error.httpCode == 429) {
                RateLimitFeedback.showRateLimitedSnackbar(getBinding().rootPhotoViewer, error.retryAfterSeconds);
                return;
            }
            if (viewModel.getUiState().getValue() != PhotoViewerViewModel.UiState.READY) {
                // Full-screen StateView already explains initial-load failures.
                return;
            }
            int msgRes;
            if (error.networkError) {
                msgRes = R.string.photo_viewer_action_failed_offline;
            } else if (error.httpCode == 409 || error.httpCode == 422) {
                msgRes = R.string.photo_viewer_action_failed_invalid;
            } else {
                msgRes = R.string.photo_viewer_action_failed;
            }
            Snackbar.make(getBinding().rootPhotoViewer, msgRes, Snackbar.LENGTH_LONG).show();
        });
    }

    private void renderCurrentPhotoMeta() {
        if (getView() == null) return;
        List<PhotoDto> list = viewModel.getPhotos().getValue();
        PhotoDto current = viewModel.getCurrentPhoto();
        int total = list == null ? 0 : list.size();
        Integer idx = viewModel.getCurrentIndex().getValue();
        int displayIndex = (idx == null ? 0 : idx) + 1;

        if (total > 1) {
            getBinding().tvViewerCounter.setText(getString(R.string.photo_viewer_counter, displayIndex, total));
        } else {
            getBinding().tvViewerCounter.setText(R.string.photo_viewer_title);
        }

        if (current == null) {
            return;
        }

        String headline = buildHeadline(current);
        getBinding().tvViewerHeadline.setText(headline);

        String dateStr = formatCapturedAt(current.getCapturedAt());
        String precision = current.getLocationPrecision() != null
                ? current.getLocationPrecision()
                : PhotoEditModels.PRECISION_DESTINATION;
        String locText = getString(
                R.string.photo_viewer_meta_location_format,
                precisionLabel(precision),
                precision);
        getBinding().tvViewerSubtitle.setText(dateStr.isEmpty() ? locText : dateStr + " · " + locText);

        if (PhotoDto.STATUS_PROCESSING.equalsIgnoreCase(current.getStatus())) {
            getBinding().tvViewerStatusBadge.setText(R.string.photo_viewer_status_processing);
            getBinding().tvViewerStatusBadge.setVisibility(View.VISIBLE);
        } else if (PhotoDto.STATUS_FAILED.equalsIgnoreCase(current.getStatus())) {
            getBinding().tvViewerStatusBadge.setText(R.string.photo_viewer_status_failed);
            getBinding().tvViewerStatusBadge.setVisibility(View.VISIBLE);
        } else {
            getBinding().tvViewerStatusBadge.setVisibility(View.GONE);
        }
    }

    @NonNull
    private String buildHeadline(@NonNull PhotoDto photo) {
        StringBuilder sb = new StringBuilder();
        if (landmarkName != null && !landmarkName.trim().isEmpty()) {
            sb.append(landmarkName.trim());
        }
        if (destinationName != null && !destinationName.trim().isEmpty()) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append(destinationName.trim());
        }
        if (sb.length() == 0 && photo.getCaption() != null && !photo.getCaption().trim().isEmpty()) {
            sb.append(photo.getCaption().trim());
        }
        if (sb.length() == 0) {
            sb.append(getString(R.string.app_name));
        }
        return sb.toString();
    }

    private void requestStorageAndDownload() {
        if (!isAdded()) return;
        if (PermissionRationaleHelper.isGranted(requireContext(), PermissionKind.MEDIA_STORAGE)) {
            triggerDownload();
            return;
        }
        PermissionRationaleHelper.showRationale(
                requireActivity(),
                PermissionKind.MEDIA_STORAGE,
                permission -> {
                    PermissionRationaleHelper.markPermissionAsked(requireContext(), permission);
                    storagePermissionLauncher.launch(permission);
                });
    }

    private void triggerDownload() {
        viewModel.downloadCurrentPhoto(
                getString(R.string.photo_viewer_downloaded_toast),
                getString(R.string.photo_viewer_download_failed));
    }

    private void openPhotoEditor() {
        PhotoDto current = viewModel.getCurrentPhoto();
        if (current == null || current.getId() == null) return;
        if (!PhotoDto.STATUS_READY.equalsIgnoreCase(current.getStatus())) {
            Snackbar.make(getBinding().rootPhotoViewer, R.string.photo_viewer_not_ready_for_edit, Snackbar.LENGTH_SHORT)
                    .show();
            return;
        }
        Bundle args = new Bundle();
        args.putString(PhotoEditFragment.ARG_PHOTO_ID, current.getId());
        // Edits are always rendered non-destructively from the original photo on the server
        String editSourceUrl = current.resolvePreviewUrl();
        args.putString(PhotoEditFragment.ARG_PHOTO_URL,
                editSourceUrl != null ? editSourceUrl : current.resolveDisplayUrl());
        args.putString(PhotoEditFragment.ARG_DESTINATION_NAME, destinationName);
        args.putString(PhotoEditFragment.ARG_CAPTURED_AT, current.getCapturedAt());
        navigateFromViewerSafely(R.id.nav_photo_edit, args);
    }

    private void openPhotoExport() {
        PhotoDto current = viewModel.getCurrentPhoto();
        if (current == null || current.getId() == null) return;
        if (!PhotoDto.STATUS_READY.equalsIgnoreCase(current.getStatus())) {
            Snackbar.make(getBinding().rootPhotoViewer, R.string.photo_viewer_not_ready_for_edit, Snackbar.LENGTH_SHORT)
                    .show();
            return;
        }
        Bundle args = new Bundle();
        args.putString(PhotoExportFragment.ARG_PHOTO_ID, current.getId());
        args.putString(PhotoExportFragment.ARG_PHOTO_URL, current.resolveDisplayUrl());
        args.putString(PhotoExportFragment.ARG_SOURCE_VARIANT_ID, current.resolveSourceVariantIdForExport());
        args.putString(PhotoExportFragment.ARG_PHOTO_PRECISION,
                current.getLocationPrecision() != null
                        ? current.getLocationPrecision() : PhotoEditModels.PRECISION_DESTINATION);
        args.putString(PhotoExportFragment.ARG_CAPTURED_AT, current.getCapturedAt());
        args.putString(PhotoExportFragment.ARG_DESTINATION_NAME, destinationName);
        args.putString(PhotoExportFragment.ARG_DISTRICT_NAME, districtName);
        navigateFromViewerSafely(R.id.nav_photo_export, args);
    }

    private void openLandmarkRecognition() {
        PhotoDto current = viewModel.getCurrentPhoto();
        if (current == null || current.getId() == null) return;
        Bundle args = new Bundle();
        args.putString(LandmarkRecognitionFragment.ARG_PHOTO_ID, current.getId());
        args.putString(LandmarkRecognitionFragment.ARG_PHOTO_URI, current.resolveDisplayUrl());
        String effectiveVisitId = current.getVisitId() != null ? current.getVisitId() : visitId;
        if (effectiveVisitId != null) {
            args.putString(LandmarkRecognitionFragment.ARG_VISIT_ID, effectiveVisitId);
        }
        String effectiveDestId = current.getDestinationId() != null ? current.getDestinationId() : destinationId;
        if (effectiveDestId != null) {
            args.putString(LandmarkRecognitionFragment.ARG_DESTINATION_ID, effectiveDestId);
        }
        if (destinationName != null) {
            args.putString(LandmarkRecognitionFragment.ARG_DESTINATION_NAME, destinationName);
        }
        navigateFromViewerSafely(R.id.nav_landmark_recognition, args);
    }

    private void navigateFromViewerSafely(int destinationId, @NonNull Bundle args) {
        if (!isAdded()) return;
        androidx.navigation.NavController nav = NavHostFragment.findNavController(this);
        if (nav.getCurrentDestination() != null && nav.getCurrentDestination().getId() == R.id.nav_photo_viewer) {
            nav.navigate(destinationId, args);
        }
    }

    private void showDeleteConfirmDialog() {
        if (!isAdded()) return;
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.photo_viewer_delete_title)
                .setMessage(R.string.photo_viewer_delete_message)
                .setNegativeButton(R.string.sys_action_cancel, null)
                .setPositiveButton(R.string.photo_viewer_delete_confirm, (d, which) ->
                        viewModel.deleteCurrentPhoto(getString(R.string.photo_viewer_deleted_toast)))
                .show();
    }

    private void showPrecisionDowngradeDialog() {
        PhotoDto current = viewModel.getCurrentPhoto();
        if (!isAdded() || current == null || current.getLocationPrecision() == null) return;
        List<String> allowed = PhotoEditModels.allowedPrecisionsFor(current.getLocationPrecision());
        if (allowed.size() <= 1) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        int padH = Math.round(24 * density);
        int padTop = Math.round(12 * density);
        int padBottom = Math.round(4 * density);

        LinearLayout container = new LinearLayout(requireContext());
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(padH, padTop, padH, padBottom);

        RadioGroup radioGroup = new RadioGroup(requireContext());
        radioGroup.setOrientation(RadioGroup.VERTICAL);

        final int[] selected = {0};
        for (int i = 0; i < allowed.size(); i++) {
            String p = allowed.get(i);
            MaterialRadioButton radio = new MaterialRadioButton(requireContext());
            radio.setId(View.generateViewId());
            radio.setText(precisionLabel(p) + " (" + p + ")");
            radio.setTag(i);
            int verticalPad = Math.round(6 * density);
            radio.setPadding(Math.round(8 * density), verticalPad, 0, verticalPad);
            radioGroup.addView(radio);
            if (p.equalsIgnoreCase(current.getLocationPrecision())) {
                selected[0] = i;
                radio.setChecked(true);
            }
        }
        container.addView(radioGroup);

        TextView noteView = new TextView(requireContext());
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = Math.round(10 * density);
        noteView.setLayoutParams(noteLp);
        noteView.setTextSize(13f);
        noteView.setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.error));
        noteView.setVisibility(View.GONE);
        container.addView(noteView);

        Runnable refreshNote = () -> {
            String chosen = allowed.get(selected[0]);
            if (PhotoEditModels.PRECISION_NONE.equalsIgnoreCase(chosen)) {
                noteView.setText(R.string.photo_viewer_precision_note_none);
                noteView.setVisibility(View.VISIBLE);
            } else if (PhotoEditModels.PRECISION_DISTRICT.equalsIgnoreCase(chosen)) {
                noteView.setText(R.string.photo_viewer_precision_note_district);
                noteView.setVisibility(View.VISIBLE);
            } else {
                noteView.setVisibility(View.GONE);
            }
        };
        refreshNote.run();

        radioGroup.setOnCheckedChangeListener((group, checkedId) -> {
            View rb = group.findViewById(checkedId);
            if (rb != null && rb.getTag() instanceof Integer) {
                selected[0] = (Integer) rb.getTag();
                refreshNote.run();
            }
        });

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.photo_viewer_precision_dialog_title)
                .setView(container)
                .setNegativeButton(R.string.sys_action_cancel, null)
                .setPositiveButton(R.string.photo_edit_save, (dialog, which) -> {
                    String chosen = allowed.get(selected[0]);
                    if (!chosen.equalsIgnoreCase(current.getLocationPrecision())) {
                        showPrecisionConfirmDialog(chosen);
                    }
                })
                .show();
    }

    private void showPrecisionConfirmDialog(@NonNull String chosenPrecision) {
        if (!isAdded()) return;
        String message = getString(
                R.string.photo_viewer_precision_confirm_message,
                precisionLabel(chosenPrecision),
                chosenPrecision);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.photo_viewer_precision_confirm_title)
                .setMessage(message)
                .setNegativeButton(R.string.sys_action_cancel, null)
                .setPositiveButton(R.string.photo_viewer_precision_confirm_action, (d, which) ->
                        viewModel.updateCurrentPhotoPrecision(
                                chosenPrecision, getString(R.string.photo_viewer_precision_updated)))
                .show();
    }

    @NonNull
    private String precisionLabel(@NonNull String precision) {
        switch (precision.toUpperCase(Locale.ROOT)) {
            case PhotoEditModels.PRECISION_NONE:
                return getString(R.string.precision_label_none);
            case PhotoEditModels.PRECISION_DISTRICT:
                return getString(R.string.precision_label_district);
            case PhotoEditModels.PRECISION_APPROXIMATE:
                return getString(R.string.precision_label_approximate);
            case PhotoEditModels.PRECISION_EXACT:
                return getString(R.string.precision_label_exact);
            case PhotoEditModels.PRECISION_DESTINATION:
            default:
                return getString(R.string.precision_label_destination);
        }
    }

    @NonNull
    private static String formatCapturedAt(@Nullable String iso) {
        if (iso == null || iso.trim().isEmpty()) {
            return "";
        }
        try {
            return DISPLAY_TIME.format(Instant.parse(iso.trim()));
        } catch (Exception ignored) {
            return "";
        }
    }
}
