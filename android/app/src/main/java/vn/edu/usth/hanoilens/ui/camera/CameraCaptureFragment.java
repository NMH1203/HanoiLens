package vn.edu.usth.hanoilens.ui.camera;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.core.ZoomState;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.google.common.util.concurrent.ListenableFuture;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.RecognitionUnlockResultDto;
import vn.edu.usth.hanoilens.data.repository.OfflineUploadQueueManager;
import vn.edu.usth.hanoilens.databinding.FragmentCameraCaptureBinding;
import vn.edu.usth.hanoilens.location.UnlockResult;
import vn.edu.usth.hanoilens.ui.ai.LandmarkRecognitionFragment;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper.PermissionKind;
import vn.edu.usth.hanoilens.ui.explore.HeritageExploreFragment;
import vn.edu.usth.hanoilens.viewmodel.CameraCaptureViewModel;
import vn.edu.usth.hanoilens.viewmodel.CameraCaptureViewModel.CaptureState;
import vn.edu.usth.hanoilens.viewmodel.VisitViewModel;

/**
 * P21 Camera capture screen (Task T25) built on CameraX.
 *
 * <p>Requests {@code CAMERA} permission via {@link PermissionRationaleHelper}, captures JPEG
 * frames to app cache, strips sensitive EXIF metadata prior to SHA-256 hashing and presigned
 * upload, polls {@code GET /v1/photos/{id}} until {@code READY}, displays the returned signed
 * thumbnail via Glide, and optionally launches P23 {@link LandmarkRecognitionFragment} (T37).
 */
public class CameraCaptureFragment extends BaseFragment<FragmentCameraCaptureBinding> {

    private static final int COLOR_ZOOM_SELECTED_TEXT = Color.parseColor("#1F1B17");
    private static final int COLOR_ZOOM_UNSELECTED_TEXT = Color.WHITE;

    private CameraCaptureViewModel cameraViewModel;
    private ExecutorService cameraExecutor;
    @Nullable private ProcessCameraProvider cameraProvider;
    @Nullable private Camera boundCamera;
    @Nullable private ImageCapture imageCapture;

    private boolean hostedInExploreTab = false;
    private boolean permissionDialogShownOnce = false;

    private final ActivityResultLauncher<String> cameraPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (getView() == null || !isAdded()) {
                    return;
                }
                if (Boolean.TRUE.equals(granted)) {
                    startCamera();
                    renderOverlayState(cameraViewModel.getCaptureState().getValue());
                } else {
                    renderPermissionRequiredOverlay();
                }
            });

    private final ActivityResultLauncher<String> galleryPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri == null || getView() == null || !isAdded()) {
                    return;
                }
                importPickedPhoto(uri);
            });

    @Override
    protected FragmentCameraCaptureBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentCameraCaptureBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        cameraExecutor = Executors.newSingleThreadExecutor();
        cameraViewModel = new ViewModelProvider(this).get(CameraCaptureViewModel.class);

        Fragment parent = getParentFragment();
        hostedInExploreTab = parent instanceof HeritageExploreFragment;

        applyWindowInsets();
        bindClickListeners();
        observeViewModel();

        if (hostedInExploreTab) {
            VisitViewModel visitVm = new ViewModelProvider(parent).get(VisitViewModel.class);
            visitVm.getVisit().observe(getViewLifecycleOwner(), cameraViewModel::bindVisitContext);
        } else {
            cameraViewModel.ensureActiveVisitLoaded();
        }

        checkPermissionAndStartCamera(true);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getView() == null || !isAdded()) {
            return;
        }
        if (PermissionRationaleHelper.isGranted(requireContext(), PermissionKind.CAMERA)) {
            if (boundCamera == null) {
                startCamera();
            }
            if (!hostedInExploreTab) {
                cameraViewModel.refreshActiveVisit();
            }
            renderOverlayState(cameraViewModel.getCaptureState().getValue());
        } else {
            renderPermissionRequiredOverlay();
        }
    }

    @Override
    public void onDestroyView() {
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
            cameraProvider = null;
        }
        boundCamera = null;
        imageCapture = null;
        if (cameraExecutor != null) {
            cameraExecutor.shutdown();
            cameraExecutor = null;
        }
        super.onDestroyView();
    }

    private void applyWindowInsets() {
        final float density = getResources().getDisplayMetrics().density;
        final int baseTopMargin = (int) (16 * density);
        // Floating pill bottom nav is 72dp tall + 20dp bottom margin (+ shadow), so leave 124dp clearance
        // when shown on the standalone Camera tab; inside HeritageExploreFragment, tab_heritage sits below us.
        final int baseBottomPadding = (int) ((hostedInExploreTab ? 24 : 124) * density);

        View controls = getBinding().layoutCameraControls;
        controls.setPadding(
                controls.getPaddingLeft(),
                controls.getPaddingTop(),
                controls.getPaddingRight(),
                baseBottomPadding);

        ViewCompat.setOnApplyWindowInsetsListener(getBinding().rootCameraCapture, (v, windowInsets) -> {
            if (getView() == null) {
                return windowInsets;
            }
            Insets sysBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            if (!hostedInExploreTab) {
                ViewGroup.MarginLayoutParams topLp =
                        (ViewGroup.MarginLayoutParams) getBinding().layoutCameraTopPill.getLayoutParams();
                topLp.topMargin = baseTopMargin + sysBars.top;
                getBinding().layoutCameraTopPill.setLayoutParams(topLp);
            }
            View bottomControls = getBinding().layoutCameraControls;
            int extraBottom = hostedInExploreTab ? 0 : sysBars.bottom;
            bottomControls.setPadding(
                    bottomControls.getPaddingLeft(),
                    bottomControls.getPaddingTop(),
                    bottomControls.getPaddingRight(),
                    baseBottomPadding + extraBottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(getBinding().rootCameraCapture);
    }

    private void bindClickListeners() {
        getBinding().btnCameraShutter.setOnClickListener(v -> capturePhoto());
        getBinding().btnCameraGallery.setOnClickListener(v -> galleryPickerLauncher.launch("image/*"));
        getBinding().btnCameraFlash.setOnClickListener(v -> cameraViewModel.cycleFlashMode());
        getBinding().btnCameraSwitch.setOnClickListener(v -> cameraViewModel.toggleCameraLens());

        getBinding().btnZoom05x.setOnClickListener(v ->
                cameraViewModel.selectZoomRatio(CameraCaptureViewModel.ZOOM_ULTRA_WIDE));
        getBinding().btnZoom1x.setOnClickListener(v ->
                cameraViewModel.selectZoomRatio(CameraCaptureViewModel.ZOOM_DEFAULT));
        getBinding().btnZoom2x.setOnClickListener(v ->
                cameraViewModel.selectZoomRatio(CameraCaptureViewModel.ZOOM_TELE));

        getBinding().cardCameraThumbnail.setOnClickListener(v -> {
            if (Boolean.TRUE.equals(cameraViewModel.getThumbnailLoadFailed().getValue())) {
                cameraViewModel.retryThumbnailLoad();
            } else if (cameraViewModel.getCaptureState().getValue() == CaptureState.PROCESSING) {
                cameraViewModel.refreshLatestPhotoStatus();
            } else {
                launchRecognitionIfReady();
            }
        });
        getBinding().btnCameraRecognize.setOnClickListener(v -> launchRecognitionIfReady());
        getBinding().tvCameraStatus.setOnClickListener(v -> {
            if (Boolean.TRUE.equals(cameraViewModel.getThumbnailLoadFailed().getValue())) {
                cameraViewModel.retryThumbnailLoad();
            } else if (cameraViewModel.getCaptureState().getValue() == CaptureState.PROCESSING) {
                cameraViewModel.refreshLatestPhotoStatus();
            } else if (cameraViewModel.getCaptureState().getValue() == CaptureState.QUEUED_OFFLINE) {
                cameraViewModel.retryQueuedOfflineUploads();
            }
        });
    }

    private void observeViewModel() {
        cameraViewModel.getVisitUploads().observe(getViewLifecycleOwner(), cameraViewModel::onVisitUploadsChanged);
        cameraViewModel.getCaptureState().observe(getViewLifecycleOwner(), this::renderCaptureState);
        cameraViewModel.getProcessingTimedOut().observe(getViewLifecycleOwner(), timedOut ->
                renderCaptureState(cameraViewModel.getCaptureState().getValue()));
        cameraViewModel.getThumbnailLoadFailed().observe(getViewLifecycleOwner(), failed ->
                renderCaptureState(cameraViewModel.getCaptureState().getValue()));
        cameraViewModel.getHasActiveVisit().observe(getViewLifecycleOwner(), hasVisit -> {
            if (getView() == null || !isAdded()) {
                return;
            }
            boolean active = Boolean.TRUE.equals(hasVisit);
            getBinding().tvCameraHint.setText(active
                    ? R.string.camera_optional_recognition_hint
                    : R.string.camera_unlock_heritage_hint);
            CaptureState current = cameraViewModel.getCaptureState().getValue();
            boolean busy = current == CaptureState.CAPTURING || current == CaptureState.RECOGNIZING_HERITAGE;
            getBinding().btnCameraShutter.setEnabled(!busy);
            getBinding().btnCameraGallery.setEnabled(!busy);
            renderOverlayState(current);
        });

        cameraViewModel.getHeritageUnlockedEvent().observe(getViewLifecycleOwner(), event -> {
            if (event == null || getView() == null || !isAdded()) {
                return;
            }
            RecognitionUnlockResultDto unlocked = event.getContentIfNotHandled();
            if (unlocked == null || !unlocked.isRecognized()) {
                return;
            }
            Bundle args = new Bundle();
            args.putString(UnlockResult.ARG_VISIT_ID, unlocked.getVisitId());
            args.putString(UnlockResult.ARG_DESTINATION_ID, unlocked.getDestinationId());
            args.putString(UnlockResult.ARG_DESTINATION_NAME,
                    unlocked.getDestinationName() == null ? "" : unlocked.getDestinationName());
            args.putBoolean(UnlockResult.ARG_NEW_STAMP, unlocked.isNewStamp());
            args.putString(UnlockResult.ARG_STAMP_ARTWORK_URL, unlocked.getStampArtworkUrl());
            args.putInt(UnlockResult.ARG_LANDMARK_COUNT, 0);
            findNavControllerSafely().navigate(R.id.action_global_unlocked, args);
        });

        cameraViewModel.getLatestThumbnailUrl().observe(getViewLifecycleOwner(), thumbnailUrl -> {
            if (getView() == null) {
                return;
            }
            if (thumbnailUrl == null || thumbnailUrl.isEmpty()) {
                Glide.with(this).clear(getBinding().ivCameraThumbnail);
                getBinding().ivCameraThumbnail.setImageDrawable(null);
                return;
            }
            getBinding().cardCameraThumbnail.setVisibility(View.VISIBLE);
            Glide.with(this)
                    .load(thumbnailUrl)
                    .centerCrop()
                    .listener(new RequestListener<Drawable>() {
                        @Override
                        public boolean onLoadFailed(
                                @Nullable GlideException e,
                                Object model,
                                Target<Drawable> target,
                                boolean isFirstResource) {
                            cameraViewModel.onThumbnailLoadFailed();
                            return false;
                        }

                        @Override
                        public boolean onResourceReady(
                                Drawable resource,
                                Object model,
                                Target<Drawable> target,
                                DataSource dataSource,
                                boolean isFirstResource) {
                            cameraViewModel.onThumbnailLoaded();
                            return false;
                        }
                    })
                    .into(getBinding().ivCameraThumbnail);
        });

        cameraViewModel.getFlashMode().observe(getViewLifecycleOwner(), mode -> {
            if (getView() == null || mode == null) {
                return;
            }
            renderFlashIcon(mode);
            if (imageCapture != null) {
                imageCapture.setFlashMode(mode);
            }
        });

        cameraViewModel.getLensFacing().observe(getViewLifecycleOwner(), lens -> {
            if (getView() == null || lens == null) {
                return;
            }
            if (PermissionRationaleHelper.isGranted(requireContext(), PermissionKind.CAMERA)
                    && cameraProvider != null) {
                bindCameraUseCases();
            }
        });

        cameraViewModel.getSelectedZoomRatio().observe(getViewLifecycleOwner(), ratio -> {
            if (getView() == null || ratio == null) {
                return;
            }
            renderZoomPills(ratio);
            applyZoomToCamera(ratio);
        });
    }

    private void checkPermissionAndStartCamera(boolean requestIfMissing) {
        if (PermissionRationaleHelper.isGranted(requireContext(), PermissionKind.CAMERA)) {
            startCamera();
            return;
        }
        renderPermissionRequiredOverlay();
        if (requestIfMissing && !permissionDialogShownOnce) {
            permissionDialogShownOnce = true;
            requestCameraPermissionWithRationale();
        }
    }

    private void requestCameraPermissionWithRationale() {
        if (!isAdded()) {
            return;
        }
        PermissionRationaleHelper.showRationale(
                requireActivity(),
                PermissionKind.CAMERA,
                new PermissionRationaleHelper.RationaleCallback() {
                    @Override
                    public void onProceedToSystemPrompt(@NonNull String androidPermission) {
                        cameraPermissionLauncher.launch(androidPermission);
                    }

                    @Override
                    public void onDeferred() {
                        if (getView() != null) {
                            renderPermissionRequiredOverlay();
                        }
                    }
                });
    }

    private void startCamera() {
        if (!isAdded() || getView() == null) {
            return;
        }
        ListenableFuture<ProcessCameraProvider> future =
                ProcessCameraProvider.getInstance(requireContext());
        future.addListener(() -> {
            if (getView() == null || !isAdded()) {
                return;
            }
            try {
                cameraProvider = future.get();
                bindCameraUseCases();
            } catch (Exception ignored) {
                cameraViewModel.onCaptureFailed();
            }
        }, ContextCompat.getMainExecutor(requireContext()));
    }

    private void bindCameraUseCases() {
        if (cameraProvider == null || getView() == null || !isAdded()) {
            return;
        }
        Integer desiredLensObj = cameraViewModel.getLensFacing().getValue();
        int desiredLens = desiredLensObj == null ? CameraSelector.LENS_FACING_BACK : desiredLensObj;

        CameraSelector selector = resolveAvailableSelector(cameraProvider, desiredLens);
        if (selector == null) {
            return;
        }

        Preview preview = new Preview.Builder().build();
        preview.setSurfaceProvider(getBinding().previewCameraViewfinder.getSurfaceProvider());

        Integer flashObj = cameraViewModel.getFlashMode().getValue();
        int flash = flashObj == null ? ImageCapture.FLASH_MODE_OFF : flashObj;
        imageCapture = new ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setFlashMode(flash)
                .build();

        try {
            cameraProvider.unbindAll();
            boundCamera = cameraProvider.bindToLifecycle(
                    getViewLifecycleOwner(), selector, preview, imageCapture);

            Float zoom = cameraViewModel.getSelectedZoomRatio().getValue();
            applyZoomToCamera(zoom == null ? CameraCaptureViewModel.ZOOM_DEFAULT : zoom);
        } catch (Exception ignored) {
            boundCamera = null;
            imageCapture = null;
            cameraViewModel.onCaptureFailed();
        }
    }

    @Nullable
    private CameraSelector resolveAvailableSelector(
            @NonNull ProcessCameraProvider provider, int desiredLens) {
        CameraSelector primary = new CameraSelector.Builder()
                .requireLensFacing(desiredLens)
                .build();
        try {
            if (provider.hasCamera(primary)) {
                return primary;
            }
            int fallbackLens = desiredLens == CameraSelector.LENS_FACING_BACK
                    ? CameraSelector.LENS_FACING_FRONT
                    : CameraSelector.LENS_FACING_BACK;
            CameraSelector fallback = new CameraSelector.Builder()
                    .requireLensFacing(fallbackLens)
                    .build();
            if (provider.hasCamera(fallback)) {
                return fallback;
            }
        } catch (Exception ignored) {
            return CameraSelector.DEFAULT_BACK_CAMERA;
        }
        return null;
    }

    private void applyZoomToCamera(float requestedRatio) {
        if (boundCamera == null) {
            return;
        }
        ZoomState state = boundCamera.getCameraInfo().getZoomState().getValue();
        float clamped = requestedRatio;
        if (state != null) {
            clamped = Math.max(state.getMinZoomRatio(), Math.min(requestedRatio, state.getMaxZoomRatio()));
        }
        boundCamera.getCameraControl().setZoomRatio(clamped);
    }

    private void capturePhoto() {
        if (!isAdded() || getView() == null) {
            return;
        }
        if (!PermissionRationaleHelper.isGranted(requireContext(), PermissionKind.CAMERA)) {
            requestCameraPermissionWithRationale();
            return;
        }
        if (imageCapture == null || cameraExecutor == null) {
            return;
        }

        File photoFile = createPendingTempFile("capture_");
        ImageCapture.OutputFileOptions outputOptions =
                new ImageCapture.OutputFileOptions.Builder(photoFile).build();

        cameraViewModel.onCaptureStarted();
        imageCapture.takePicture(
                outputOptions,
                cameraExecutor,
                new ImageCapture.OnImageSavedCallback() {
                    @Override
                    public void onImageSaved(@NonNull ImageCapture.OutputFileResults outputFileResults) {
                        handlePhotoFile(photoFile);
                    }

                    @Override
                    public void onError(@NonNull ImageCaptureException exception) {
                        if (photoFile.exists()) {
                            //noinspection ResultOfMethodCallIgnored
                            photoFile.delete();
                        }
                        cameraViewModel.onCaptureFailed();
                    }
                });
    }

    private void importPickedPhoto(@NonNull Uri uri) {
        if (cameraExecutor == null || !isAdded()) {
            return;
        }
        final Context appContext = requireContext().getApplicationContext();
        cameraViewModel.onCaptureStarted();
        cameraExecutor.execute(() -> {
            File target = createPendingTempFile("pick_");
            try (InputStream in = appContext.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(target)) {
                if (in == null) {
                    throw new IllegalStateException("Cannot open selected image");
                }
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                handlePhotoFile(target);
            } catch (Exception ex) {
                if (target.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    target.delete();
                }
                cameraViewModel.onCaptureFailed();
            }
        });
    }

    private void handlePhotoFile(@NonNull File photoFile) {
        if (cameraViewModel.hasActiveVisit()) {
            cameraViewModel.uploadCapturedPhoto(photoFile);
            return;
        }
        Location fix = readBestEffortLocation();
        Double lat = fix == null ? null : fix.getLatitude();
        Double lon = fix == null ? null : fix.getLongitude();
        cameraViewModel.recognizeAndUnlockHeritageFromFile(photoFile, lat, lon);
    }

    @NonNull
    private File createPendingTempFile(@NonNull String prefix) {
        File pendingDir = new File(requireContext().getFilesDir(), "pending_uploads");
        if (!pendingDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            pendingDir.mkdirs();
        }
        return new File(pendingDir, prefix + System.currentTimeMillis() + ".jpg");
    }

    @Nullable
    private Location readBestEffortLocation() {
        if (!isAdded()) {
            return null;
        }
        Context ctx = requireContext();
        boolean hasFine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!hasFine && !hasCoarse) {
            return null;
        }
        try {
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) {
                return null;
            }
            Location best = null;
            for (String provider : lm.getProviders(true)) {
                Location candidate = lm.getLastKnownLocation(provider);
                if (candidate != null && (best == null || candidate.getTime() > best.getTime())) {
                    best = candidate;
                }
            }
            return best;
        } catch (SecurityException ignored) {
            return null;
        }
    }

    private void renderCaptureState(@Nullable CaptureState state) {
        if (getView() == null || !isAdded()) {
            return;
        }
        renderOverlayState(state);

        CaptureState safeState = state == null ? CaptureState.IDLE : state;
        boolean busy = safeState == CaptureState.CAPTURING || safeState == CaptureState.RECOGNIZING_HERITAGE;
        getBinding().btnCameraShutter.setEnabled(!busy);
        getBinding().btnCameraGallery.setEnabled(!busy);

        boolean showProgress = safeState == CaptureState.CAPTURING
                || safeState == CaptureState.RECOGNIZING_HERITAGE
                || safeState == CaptureState.UPLOADING
                || (safeState == CaptureState.PROCESSING
                        && !Boolean.TRUE.equals(cameraViewModel.getProcessingTimedOut().getValue()));
        getBinding().progressCameraUpload.setVisibility(showProgress ? View.VISIBLE : View.GONE);

        boolean hasPhotoCard = showProgress
                || safeState == CaptureState.PROCESSING
                || safeState == CaptureState.READY
                || cameraViewModel.getLatestThumbnailUrl().getValue() != null;
        getBinding().cardCameraThumbnail.setVisibility(hasPhotoCard ? View.VISIBLE : View.GONE);

        boolean canRecognize = safeState == CaptureState.READY
                && cameraViewModel.getLatestPhotoId().getValue() != null;
        getBinding().btnCameraRecognize.setVisibility(canRecognize ? View.VISIBLE : View.GONE);

        TextView statusPill = getBinding().tvCameraStatus;
        if (Boolean.TRUE.equals(cameraViewModel.getThumbnailLoadFailed().getValue())
                && safeState == CaptureState.READY) {
            statusPill.setText(R.string.camera_status_thumbnail_failed);
            statusPill.setVisibility(View.VISIBLE);
            return;
        }
        switch (safeState) {
            case CAPTURING:
                statusPill.setText(R.string.camera_status_capturing);
                statusPill.setVisibility(View.VISIBLE);
                break;
            case RECOGNIZING_HERITAGE:
                statusPill.setText(R.string.camera_status_recognizing_heritage);
                statusPill.setVisibility(View.VISIBLE);
                break;
            case UPLOADING:
                statusPill.setText(R.string.camera_status_uploading);
                statusPill.setVisibility(View.VISIBLE);
                break;
            case PROCESSING:
                statusPill.setText(Boolean.TRUE.equals(cameraViewModel.getProcessingTimedOut().getValue())
                        ? R.string.camera_status_processing_timeout
                        : R.string.camera_status_processing);
                statusPill.setVisibility(View.VISIBLE);
                break;
            case READY:
                statusPill.setText(R.string.camera_status_ready);
                statusPill.setVisibility(View.VISIBLE);
                break;
            case QUEUED_OFFLINE:
                statusPill.setText(R.string.camera_status_queued_offline);
                statusPill.setVisibility(View.VISIBLE);
                break;
            case FAILED:
                statusPill.setText(resolveErrorMessage(cameraViewModel.getStatusErrorCode().getValue()));
                statusPill.setVisibility(View.VISIBLE);
                break;
            case NO_ACTIVE_VISIT:
            case IDLE:
            default:
                statusPill.setVisibility(View.GONE);
                break;
        }
    }

    private void renderOverlayState(@Nullable CaptureState state) {
        if (getView() == null || !isAdded()) {
            return;
        }
        if (!PermissionRationaleHelper.isGranted(requireContext(), PermissionKind.CAMERA)) {
            renderPermissionRequiredOverlay();
            return;
        }
        getBinding().layoutCameraEmptyState.setVisibility(View.GONE);
    }

    private void renderPermissionRequiredOverlay() {
        if (getView() == null || !isAdded()) {
            return;
        }
        getBinding().layoutCameraEmptyState.setVisibility(View.VISIBLE);
        getBinding().tvCameraEmptyTitle.setText(R.string.camera_permission_needed_title);
        getBinding().tvCameraEmptyBody.setText(R.string.camera_permission_needed_body);
        getBinding().btnCameraEmptyAction.setText(R.string.camera_permission_grant_action);
        getBinding().btnCameraEmptyAction.setOnClickListener(v -> requestCameraPermissionWithRationale());
    }

    private void renderFlashIcon(int mode) {
        if (mode == ImageCapture.FLASH_MODE_ON) {
            getBinding().btnCameraFlash.setImageResource(R.drawable.ic_camera_flash_on);
            getBinding().btnCameraFlash.setContentDescription(getString(R.string.camera_flash_on_cd));
        } else if (mode == ImageCapture.FLASH_MODE_AUTO) {
            getBinding().btnCameraFlash.setImageResource(R.drawable.ic_camera_flash_auto);
            getBinding().btnCameraFlash.setContentDescription(getString(R.string.camera_flash_auto_cd));
        } else {
            getBinding().btnCameraFlash.setImageResource(R.drawable.ic_camera_flash_off);
            getBinding().btnCameraFlash.setContentDescription(getString(R.string.camera_flash_off_cd));
        }
    }

    private void renderZoomPills(float selectedRatio) {
        styleZoomChip(getBinding().btnZoom05x, Math.abs(selectedRatio - CameraCaptureViewModel.ZOOM_ULTRA_WIDE) < 0.05f);
        styleZoomChip(getBinding().btnZoom1x, Math.abs(selectedRatio - CameraCaptureViewModel.ZOOM_DEFAULT) < 0.05f);
        styleZoomChip(getBinding().btnZoom2x, Math.abs(selectedRatio - CameraCaptureViewModel.ZOOM_TELE) < 0.05f);
    }

    private void styleZoomChip(@NonNull TextView chip, boolean selected) {
        chip.setBackgroundResource(selected
                ? R.drawable.bg_camera_zoom_selected
                : R.drawable.bg_camera_zoom_unselected);
        chip.setTextColor(selected ? COLOR_ZOOM_SELECTED_TEXT : COLOR_ZOOM_UNSELECTED_TEXT);
    }

    private int resolveErrorMessage(@Nullable String errorCode) {
        if (OfflineUploadQueueManager.ERROR_TOO_LARGE.equals(errorCode)) {
            return R.string.camera_error_too_large;
        }
        if (OfflineUploadQueueManager.ERROR_UNSUPPORTED_MEDIA_TYPE.equals(errorCode)) {
            return R.string.camera_error_unsupported;
        }
        if ("PRECISION_ESCALATION".equals(errorCode)) {
            return R.string.camera_error_precision_escalation;
        }
        if ("CAPTURE_FAILED".equals(errorCode)) {
            return R.string.camera_error_capture;
        }
        if (CameraCaptureViewModel.ERROR_HERITAGE_UNKNOWN.equals(errorCode)) {
            return R.string.camera_error_heritage_unknown;
        }
        if (CameraCaptureViewModel.ERROR_AI_UNAVAILABLE.equals(errorCode)) {
            return R.string.camera_error_ai_unavailable;
        }
        if (CameraCaptureViewModel.ERROR_ACTIVE_VISIT_EXISTS.equals(errorCode)) {
            return R.string.camera_error_active_visit_exists;
        }
        return R.string.camera_status_failed;
    }

    private void launchRecognitionIfReady() {
        String photoId = cameraViewModel.getLatestPhotoId().getValue();
        if (photoId == null || photoId.trim().isEmpty()) {
            return;
        }
        Bundle args = new Bundle();
        args.putString(LandmarkRecognitionFragment.ARG_PHOTO_ID, photoId);
        String thumbnailUrl = cameraViewModel.getLatestThumbnailUrl().getValue();
        if (thumbnailUrl != null && !thumbnailUrl.isEmpty()) {
            args.putString(LandmarkRecognitionFragment.ARG_PHOTO_URI, thumbnailUrl);
        }
        if (cameraViewModel.getActiveVisitId() != null) {
            args.putString(LandmarkRecognitionFragment.ARG_VISIT_ID, cameraViewModel.getActiveVisitId());
        }
        if (cameraViewModel.getActiveDestinationId() != null) {
            args.putString(LandmarkRecognitionFragment.ARG_DESTINATION_ID, cameraViewModel.getActiveDestinationId());
        }
        args.putString(LandmarkRecognitionFragment.ARG_DESTINATION_NAME, cameraViewModel.getActiveDestinationName());
        findNavControllerSafely().navigate(R.id.nav_landmark_recognition, args);
    }

    private void navigateToExplore() {
        findNavControllerSafely().navigate(R.id.nav_explore);
    }

    @NonNull
    private NavController findNavControllerSafely() {
        Fragment parent = getParentFragment();
        if (parent instanceof HeritageExploreFragment) {
            return NavHostFragment.findNavController(parent);
        }
        return NavHostFragment.findNavController(this);
    }
}
