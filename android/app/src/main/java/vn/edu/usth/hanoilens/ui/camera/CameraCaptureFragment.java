package vn.edu.usth.hanoilens.ui.camera;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.repository.OfflineUploadQueueManager;
import vn.edu.usth.hanoilens.databinding.FragmentCameraCaptureBinding;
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
    private static final long SHUTTER_FLASH_IN_MS = 40L;
    private static final long SHUTTER_FLASH_OUT_MS = 130L;
    private static final float SHUTTER_FLASH_PEAK_ALPHA = 0.85f;
    private static final int INSTANT_THUMB_MAX_PX = 160;

    private CameraCaptureViewModel cameraViewModel;
    private ExecutorService cameraExecutor;
    @Nullable private ProcessCameraProvider cameraProvider;
    @Nullable private Camera boundCamera;
    @Nullable private ImageCapture imageCapture;
    @Nullable private Bitmap instantPreviewBitmap;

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
            if (!hostedInExploreTab && !cameraViewModel.hasActiveVisit()) {
                cameraViewModel.ensureActiveVisitLoaded();
            }
            renderOverlayState(cameraViewModel.getCaptureState().getValue());
        } else {
            renderPermissionRequiredOverlay();
        }
    }

    @Override
    public void onDestroyView() {
        if (getView() != null) {
            getBinding().viewCameraShutterFlash.animate().cancel();
            getBinding().btnCameraShutter.animate().cancel();
            getBinding().cardCameraThumbnail.animate().cancel();
        }
        instantPreviewBitmap = null;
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
            CaptureState current = cameraViewModel.getCaptureState().getValue();
            boolean busy = current == CaptureState.CAPTURING;
            getBinding().btnCameraShutter.setEnabled(!busy && Boolean.TRUE.equals(hasVisit));
            renderOverlayState(current);
        });

        cameraViewModel.getLatestThumbnailUrl().observe(getViewLifecycleOwner(), thumbnailUrl -> {
            if (getView() == null) {
                return;
            }
            if (thumbnailUrl == null || thumbnailUrl.isEmpty()) {
                Glide.with(this).clear(getBinding().ivCameraThumbnail);
                if (instantPreviewBitmap != null
                        && isCaptureInFlight(cameraViewModel.getCaptureState().getValue())) {
                    getBinding().cardCameraThumbnail.setVisibility(View.VISIBLE);
                    getBinding().ivCameraThumbnail.setImageBitmap(instantPreviewBitmap);
                } else {
                    getBinding().ivCameraThumbnail.setImageDrawable(null);
                }
                return;
            }
            getBinding().cardCameraThumbnail.setVisibility(View.VISIBLE);
            Drawable currentPlaceholder = getBinding().ivCameraThumbnail.getDrawable();
            Glide.with(this)
                    .load(thumbnailUrl)
                    .placeholder(currentPlaceholder)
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
                            instantPreviewBitmap = null;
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
        if (!cameraViewModel.hasActiveVisit()) {
            renderOverlayState(CaptureState.NO_ACTIVE_VISIT);
            return;
        }
        if (imageCapture == null || cameraExecutor == null) {
            return;
        }

        File pendingDir = new File(requireContext().getFilesDir(), "pending_uploads");
        if (!pendingDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            pendingDir.mkdirs();
        }
        File photoFile = new File(
                pendingDir,
                "capture_" + System.currentTimeMillis() + ".jpg");
        ImageCapture.OutputFileOptions outputOptions =
                new ImageCapture.OutputFileOptions.Builder(photoFile).build();

        triggerShutterFeedback();
        cameraViewModel.onCaptureStarted();
        imageCapture.takePicture(
                outputOptions,
                cameraExecutor,
                new ImageCapture.OnImageSavedCallback() {
                    @Override
                    public void onImageSaved(@NonNull ImageCapture.OutputFileResults outputFileResults) {
                        cameraViewModel.uploadCapturedPhoto(photoFile);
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

    private void renderCaptureState(@Nullable CaptureState state) {
        if (getView() == null || !isAdded()) {
            return;
        }
        renderOverlayState(state);

        CaptureState safeState = state == null ? CaptureState.IDLE : state;
        if (safeState == CaptureState.FAILED || safeState == CaptureState.NO_ACTIVE_VISIT) {
            instantPreviewBitmap = null;
            if (cameraViewModel.getLatestThumbnailUrl().getValue() == null) {
                getBinding().ivCameraThumbnail.setImageDrawable(null);
            }
        }
        boolean busy = safeState == CaptureState.CAPTURING;
        getBinding().btnCameraShutter.setEnabled(!busy && cameraViewModel.hasActiveVisit());

        boolean showProgress = safeState == CaptureState.CAPTURING
                || safeState == CaptureState.UPLOADING
                || (safeState == CaptureState.PROCESSING
                        && !Boolean.TRUE.equals(cameraViewModel.getProcessingTimedOut().getValue()));
        getBinding().progressCameraUpload.setVisibility(showProgress ? View.VISIBLE : View.GONE);

        boolean hasPhotoCard = showProgress
                || safeState == CaptureState.PROCESSING
                || safeState == CaptureState.READY
                || instantPreviewBitmap != null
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
        if (state == CaptureState.NO_ACTIVE_VISIT) {
            getBinding().layoutCameraEmptyState.setVisibility(View.VISIBLE);
            getBinding().tvCameraEmptyTitle.setText(R.string.camera_no_visit_title);
            getBinding().tvCameraEmptyBody.setText(R.string.camera_no_visit_body);
            getBinding().btnCameraEmptyAction.setText(R.string.camera_no_visit_action);
            getBinding().btnCameraEmptyAction.setOnClickListener(v -> navigateToExplore());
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

    private void triggerShutterFeedback() {
        if (getView() == null || !isAdded()) {
            return;
        }
        View shutterBtn = getBinding().btnCameraShutter;
        shutterBtn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        shutterBtn.animate().cancel();
        shutterBtn.animate()
                .scaleX(0.88f)
                .scaleY(0.88f)
                .setDuration(55L)
                .withEndAction(() -> {
                    if (getView() == null) return;
                    shutterBtn.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(120L)
                            .setInterpolator(new OvershootInterpolator(1.6f))
                            .start();
                })
                .start();

        View flashOverlay = getBinding().viewCameraShutterFlash;
        flashOverlay.animate().cancel();
        flashOverlay.setAlpha(0f);
        flashOverlay.setVisibility(View.VISIBLE);
        flashOverlay.animate()
                .alpha(SHUTTER_FLASH_PEAK_ALPHA)
                .setDuration(SHUTTER_FLASH_IN_MS)
                .withEndAction(() -> {
                    if (getView() == null) return;
                    flashOverlay.animate()
                            .alpha(0f)
                            .setDuration(SHUTTER_FLASH_OUT_MS)
                            .withEndAction(() -> {
                                if (getView() != null) {
                                    flashOverlay.setVisibility(View.GONE);
                                }
                            })
                            .start();
                })
                .start();

        Bitmap liveSnap = getBinding().previewCameraViewfinder.getBitmap();
        if (liveSnap != null) {
            instantPreviewBitmap = createInstantThumbnail(liveSnap);
            if (instantPreviewBitmap != liveSnap) {
                liveSnap.recycle();
            }
            Glide.with(this).clear(getBinding().ivCameraThumbnail);
            getBinding().ivCameraThumbnail.setImageBitmap(instantPreviewBitmap);
            View thumbCard = getBinding().cardCameraThumbnail;
            thumbCard.setVisibility(View.VISIBLE);
            thumbCard.animate().cancel();
            thumbCard.setScaleX(0.72f);
            thumbCard.setScaleY(0.72f);
            thumbCard.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(160L)
                    .setInterpolator(new OvershootInterpolator(1.4f))
                    .start();
        }
    }

    @NonNull
    private static Bitmap createInstantThumbnail(@NonNull Bitmap source) {
        int w = source.getWidth();
        int h = source.getHeight();
        int maxEdge = Math.max(w, h);
        if (maxEdge <= INSTANT_THUMB_MAX_PX || w <= 0 || h <= 0) {
            return source;
        }
        float scale = (float) INSTANT_THUMB_MAX_PX / (float) maxEdge;
        int dstW = Math.max(1, Math.round(w * scale));
        int dstH = Math.max(1, Math.round(h * scale));
        return Bitmap.createScaledBitmap(source, dstW, dstH, true);
    }

    private static boolean isCaptureInFlight(@Nullable CaptureState state) {
        return state == CaptureState.CAPTURING
                || state == CaptureState.UPLOADING
                || state == CaptureState.PROCESSING
                || state == CaptureState.QUEUED_OFFLINE;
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
