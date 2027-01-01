package vn.edu.usth.hanoilens.ui.journal;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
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
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.google.android.material.chip.Chip;
import com.google.android.material.snackbar.Snackbar;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels;
import vn.edu.usth.hanoilens.data.repository.PhotoMediaRepository;
import vn.edu.usth.hanoilens.databinding.FragmentPhotoExportBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper.PermissionKind;
import vn.edu.usth.hanoilens.ui.common.RateLimitFeedback;
import vn.edu.usth.hanoilens.util.JourneyStampRenderer;
import vn.edu.usth.hanoilens.viewmodel.PhotoExportViewModel;
import vn.edu.usth.hanoilens.viewmodel.PhotoExportViewModel.ExportUiState;

/**
 * P39 Journey Stamp Export screen (Task T56): live stamp preview, style/fields/precision pickers
 * capped at the photo's permitted {@code locationPrecision}, EXIF privacy banner, server export +
 * poll ({@code POST /v1/photos/{photoId}/exports} -> {@code GET /v1/exports/{exportId}}), and
 * EXIF-verified gallery Save + {@code FileProvider} Share.
 */
public class PhotoExportFragment extends BaseFragment<FragmentPhotoExportBinding> {

    public static final String ARG_PHOTO_ID = "photoId";
    public static final String ARG_PHOTO_URL = "photoUrl";
    public static final String ARG_SOURCE_VARIANT_ID = "sourceVariantId";
    public static final String ARG_PHOTO_PRECISION = "photoPrecision";
    public static final String ARG_CAPTURED_AT = "capturedAt";
    public static final String ARG_DESTINATION_NAME = "destinationName";
    public static final String ARG_DISTRICT_NAME = "districtName";

    private static final DateTimeFormatter STAMP_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd · MM · yyyy  HH:mm", Locale.ROOT)
                    .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private PhotoExportViewModel viewModel;
    private Bitmap sourceBitmap;
    private String photoUrl;
    private String destinationName;
    private String districtName;
    private String dateDisplay = "";
    @Nullable
    private ExecutorService previewExecutor;
    private final AtomicLong previewRequestSeq = new AtomicLong(0);
    private boolean syncingChips = false;

    private final ActivityResultLauncher<String> storagePermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    viewModel.saveReadyExportToGallery(
                            getString(R.string.photo_export_saved_toast),
                            getString(R.string.photo_export_failed));
                }
            });

    @Override
    protected FragmentPhotoExportBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentPhotoExportBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(PhotoExportViewModel.class);

        Bundle args = getArguments() == null ? new Bundle() : getArguments();
        String photoId = args.getString(ARG_PHOTO_ID, "");
        photoUrl = args.getString(ARG_PHOTO_URL, null);
        String sourceVariantId = args.getString(ARG_SOURCE_VARIANT_ID, null);
        String photoPrecision = args.getString(ARG_PHOTO_PRECISION, PhotoEditModels.PRECISION_DESTINATION);
        destinationName = args.getString(ARG_DESTINATION_NAME, null);
        districtName = args.getString(ARG_DISTRICT_NAME, null);
        dateDisplay = formatStampDate(args.getString(ARG_CAPTURED_AT, null));

        applySystemBarInsets();
        getBinding().includeExportPrivacyBanner.tvPrivacyBannerText.setText(R.string.photo_export_privacy_banner);

        viewModel.initIfNeeded(photoId, sourceVariantId, photoPrecision);

        setupStyleChips();
        setupFieldChips();
        populateCappedPrecisionChips();
        bindActions();
        observeViewModel();
        loadSourceBitmap();
    }

    private void applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(getBinding().rootPhotoExport, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(0, bars.top, 0, bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(getBinding().rootPhotoExport);
    }

    private void setupStyleChips() {
        getBinding().chipStyleMinimalist.setOnClickListener(v -> viewModel.selectStyle(PhotoEditModels.STYLE_MINIMALIST));
        getBinding().chipStylePostcard.setOnClickListener(v -> viewModel.selectStyle(PhotoEditModels.STYLE_POSTCARD));
        getBinding().chipStyleFilmBorder.setOnClickListener(v -> viewModel.selectStyle(PhotoEditModels.STYLE_FILM_BORDER));
        getBinding().chipStyleMonogram.setOnClickListener(v -> viewModel.selectStyle(PhotoEditModels.STYLE_HERITAGE_MONOGRAM));
        getBinding().chipStyleMapStamp.setOnClickListener(v -> viewModel.selectStyle(PhotoEditModels.STYLE_MAP_STAMP));
        getBinding().chipStyleWeather.setOnClickListener(v -> viewModel.selectStyle(PhotoEditModels.STYLE_WEATHER));
    }

    private void setupFieldChips() {
        getBinding().chipFieldDestination.setOnCheckedChangeListener((b, checked) -> {
            if (!syncingChips) viewModel.toggleField(PhotoEditModels.FIELD_DESTINATION, checked);
        });
        getBinding().chipFieldDistrict.setOnCheckedChangeListener((b, checked) -> {
            if (!syncingChips) viewModel.toggleField(PhotoEditModels.FIELD_DISTRICT, checked);
        });
        getBinding().chipFieldCapturedAt.setOnCheckedChangeListener((b, checked) -> {
            if (!syncingChips) viewModel.toggleField(PhotoEditModels.FIELD_CAPTURED_AT, checked);
        });
        getBinding().chipFieldWeather.setOnCheckedChangeListener((b, checked) -> {
            if (!syncingChips) viewModel.toggleField(PhotoEditModels.FIELD_WEATHER, checked);
        });
    }

    private void syncStyleChipsFromState(@Nullable String style) {
        if (getView() == null || style == null) return;
        syncingChips = true;
        try {
            getBinding().chipStyleMinimalist.setChecked(PhotoEditModels.STYLE_MINIMALIST.equals(style));
            getBinding().chipStylePostcard.setChecked(PhotoEditModels.STYLE_POSTCARD.equals(style));
            getBinding().chipStyleFilmBorder.setChecked(PhotoEditModels.STYLE_FILM_BORDER.equals(style));
            getBinding().chipStyleMonogram.setChecked(PhotoEditModels.STYLE_HERITAGE_MONOGRAM.equals(style));
            getBinding().chipStyleMapStamp.setChecked(PhotoEditModels.STYLE_MAP_STAMP.equals(style));
            getBinding().chipStyleWeather.setChecked(PhotoEditModels.STYLE_WEATHER.equals(style));
        } finally {
            syncingChips = false;
        }
    }

    private void syncFieldChipsFromState(@Nullable Set<String> fields) {
        if (getView() == null || fields == null) return;
        syncingChips = true;
        try {
            getBinding().chipFieldDestination.setChecked(fields.contains(PhotoEditModels.FIELD_DESTINATION));
            getBinding().chipFieldDistrict.setChecked(fields.contains(PhotoEditModels.FIELD_DISTRICT));
            getBinding().chipFieldCapturedAt.setChecked(fields.contains(PhotoEditModels.FIELD_CAPTURED_AT));
            getBinding().chipFieldWeather.setChecked(fields.contains(PhotoEditModels.FIELD_WEATHER));
        } finally {
            syncingChips = false;
        }
    }

    private void populateCappedPrecisionChips() {
        List<String> allowed = viewModel.getAllowedPrecisions();
        String active = viewModel.getSelectedPrecision().getValue();
        getBinding().chipsExportPrecision.removeAllViews();
        for (String precision : allowed) {
            Chip chip = new Chip(requireContext());
            chip.setText(precisionLabel(precision));
            chip.setCheckable(true);
            chip.setChecked(precision.equalsIgnoreCase(active));
            chip.setOnClickListener(v -> viewModel.selectPrecision(precision));
            getBinding().chipsExportPrecision.addView(chip);
        }
    }

    private void bindActions() {
        getBinding().btnExportBack.setOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        getBinding().btnStartExport.setOnClickListener(v ->
                viewModel.startExport(getString(R.string.photo_export_ready_toast)));

        getBinding().btnExportSaveGallery.setOnClickListener(v -> requestStorageAndSave());

        getBinding().btnExportShare.setOnClickListener(v ->
                viewModel.shareReadyExport(getString(R.string.photo_export_failed)));
    }

    private void observeViewModel() {
        viewModel.getSelectedStyle().observe(getViewLifecycleOwner(), s -> {
            syncStyleChipsFromState(s);
            renderLivePreview();
        });
        viewModel.getSelectedFields().observe(getViewLifecycleOwner(), f -> {
            syncFieldChipsFromState(f);
            renderLivePreview();
        });
        viewModel.getSelectedPrecision().observe(getViewLifecycleOwner(), p -> renderLivePreview());

        viewModel.getExportState().observe(getViewLifecycleOwner(), state -> {
            if (getView() == null || state == null) return;
            boolean busy = state == ExportUiState.EXPORTING || state == ExportUiState.SAVING_OR_SHARING;
            getBinding().overlayExportProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
            getBinding().btnStartExport.setEnabled(!busy);
            getBinding().btnExportSaveGallery.setEnabled(!busy);
            getBinding().btnExportShare.setEnabled(!busy);

            boolean ready = state == ExportUiState.READY || state == ExportUiState.SAVING_OR_SHARING;
            getBinding().btnStartExport.setVisibility(ready ? View.GONE : View.VISIBLE);
            getBinding().layoutExportReadyActions.setVisibility(ready ? View.VISIBLE : View.GONE);
        });

        viewModel.getReadyExport().observe(getViewLifecycleOwner(), ready -> {
            if (ready != null && ready.getDownloadUrl() != null && getView() != null) {
                // Display authoritative server-rendered Journey Stamp export JPEG once READY!
                Glide.with(this)
                        .load(ready.getDownloadUrl())
                        .fitCenter()
                        .into(getBinding().ivExportPreview);
            }
        });

        viewModel.getExportError().observe(getViewLifecycleOwner(), error -> {
            if (error == null || getView() == null) return;
            viewModel.consumeExportError();
            if (error.httpCode == 429) {
                RateLimitFeedback.showRateLimitedSnackbar(getBinding().rootPhotoExport, error.retryAfterSeconds);
            } else if (PhotoMediaRepository.CODE_PRECISION_ESCALATION.equalsIgnoreCase(error.code)) {
                Snackbar.make(getBinding().rootPhotoExport, R.string.photo_export_error_precision_escalation, Snackbar.LENGTH_LONG).show();
            } else if (PhotoMediaRepository.CODE_POLL_TIMEOUT.equalsIgnoreCase(error.code)) {
                Snackbar.make(getBinding().rootPhotoExport, R.string.photo_export_error_timeout, Snackbar.LENGTH_LONG).show();
            } else if (error.networkError) {
                Snackbar.make(getBinding().rootPhotoExport, R.string.photo_export_error_offline, Snackbar.LENGTH_LONG).show();
            } else {
                Snackbar.make(getBinding().rootPhotoExport, R.string.photo_export_failed, Snackbar.LENGTH_LONG).show();
            }
        });

        viewModel.getToastEvent().observe(getViewLifecycleOwner(), msg -> {
            if (msg != null && isAdded()) {
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
                viewModel.consumeToastEvent();
            }
        });

        viewModel.getShareUriEvent().observe(getViewLifecycleOwner(), uri -> {
            if (uri != null && isAdded()) {
                launchShareIntent(uri);
                viewModel.consumeShareUriEvent();
            }
        });
    }

    private void loadSourceBitmap() {
        if (photoUrl == null || photoUrl.trim().isEmpty()) {
            return;
        }
        Glide.with(this)
                .asBitmap()
                .load(photoUrl)
                .override(800, 800)
                .into(new CustomTarget<Bitmap>() {
                    @Override
                    public void onResourceReady(@NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                        if (getView() == null) return;
                        sourceBitmap = resource;
                        renderLivePreview();
                    }

                    @Override
                    public void onLoadCleared(@Nullable Drawable placeholder) {
                    }
                });
    }

    private void renderLivePreview() {
        if (getView() == null || sourceBitmap == null) return;
        if (viewModel.getExportState().getValue() == ExportUiState.READY) {
            return;
        }
        final Bitmap base = sourceBitmap;
        final String style = viewModel.getSelectedStyle().getValue() != null
                ? viewModel.getSelectedStyle().getValue() : PhotoEditModels.STYLE_POSTCARD;
        final Set<String> fields = viewModel.getSelectedFields().getValue() != null
                ? new LinkedHashSet<>(viewModel.getSelectedFields().getValue()) : Collections.emptySet();
        final String precision = viewModel.getSelectedPrecision().getValue() != null
                ? viewModel.getSelectedPrecision().getValue() : PhotoEditModels.PRECISION_NONE;
        final String weatherSample = "Hà Nội";
        final android.content.Context appContext = requireContext().getApplicationContext();
        final long seq = previewRequestSeq.incrementAndGet();

        if (previewExecutor == null || previewExecutor.isShutdown()) {
            previewExecutor = Executors.newSingleThreadExecutor();
        }
        previewExecutor.execute(() -> {
            if (seq != previewRequestSeq.get()) {
                return;
            }
            Bitmap preview = JourneyStampRenderer.renderPreview(
                    appContext,
                    base,
                    style,
                    fields,
                    precision,
                    destinationName,
                    districtName,
                    dateDisplay,
                    weatherSample);
            android.app.Activity activity = getActivity();
            if (activity == null) return;
            activity.runOnUiThread(() -> {
                if (getView() != null
                        && seq == previewRequestSeq.get()
                        && viewModel.getExportState().getValue() != ExportUiState.READY) {
                    getBinding().ivExportPreview.setImageBitmap(preview);
                }
            });
        });
    }

    @Override
    public void onDestroyView() {
        if (previewExecutor != null) {
            previewExecutor.shutdownNow();
            previewExecutor = null;
        }
        super.onDestroyView();
    }

    private void requestStorageAndSave() {
        if (!isAdded()) return;
        if (PermissionRationaleHelper.isGranted(requireContext(), PermissionKind.MEDIA_STORAGE)) {
            viewModel.saveReadyExportToGallery(
                    getString(R.string.photo_export_saved_toast),
                    getString(R.string.photo_export_failed));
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

    private void launchShareIntent(@NonNull Uri contentUri) {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("image/jpeg");
        share.putExtra(Intent.EXTRA_STREAM, contentUri);
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(share, getString(R.string.photo_export_share_chooser)));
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
    private static String formatStampDate(@Nullable String iso) {
        if (iso == null || iso.trim().isEmpty()) {
            return "";
        }
        try {
            return STAMP_DATE_FORMAT.format(Instant.parse(iso.trim()));
        } catch (Exception ignored) {
            return "";
        }
    }
}
