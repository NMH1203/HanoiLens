package vn.edu.usth.hanoilens.ui.camera;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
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
import com.google.common.util.concurrent.ListenableFuture;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.repository.OfflineUploadQueueManager;
import vn.edu.usth.hanoilens.databinding.FragmentCameraCaptureBinding;
import vn.edu.usth.hanoilens.location.UnlockResult;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper;
import vn.edu.usth.hanoilens.ui.common.PermissionRationaleHelper.PermissionKind;
import vn.edu.usth.hanoilens.ui.explore.HeritageExploreFragment;
import vn.edu.usth.hanoilens.ui.visit.UnlockedHeritageFragment;
import vn.edu.usth.hanoilens.viewmodel.CameraCaptureViewModel;
import vn.edu.usth.hanoilens.viewmodel.CameraCaptureViewModel.CaptureState;
import vn.edu.usth.hanoilens.viewmodel.CameraCaptureViewModel.LandmarkUnlockCelebration;
import vn.edu.usth.hanoilens.viewmodel.CameraCaptureViewModel.RecognitionWaitState;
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
    private static final int COLOR_LIVE_DOT_NORMAL = Color.parseColor("#FF9E70");
    private static final int COLOR_LIVE_DOT_SLOW = Color.parseColor("#D98A21");

    private CameraCaptureViewModel cameraViewModel;
    private ExecutorService cameraExecutor;
    @Nullable private ProcessCameraProvider cameraProvider;
    @Nullable private Camera boundCamera;
    @Nullable private ImageCapture imageCapture;
    @Nullable private ObjectAnimator liveDotAnimator;
    @Nullable private String loadedPreviewSource;

    private boolean hostedInExploreTab = false;
    private boolean permissionDialogShownOnce = false;

    private final OnBackPressedCallback cancelWaitBackCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            if (cameraViewModel != null) {
                cameraViewModel.cancelRecognitionWait();
            }
        }
    };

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
        requireActivity().getOnBackPressedDispatcher()
                .addCallback(getViewLifecycleOwner(), cancelWaitBackCallback);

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
        stopScannerAnimations();
        loadedPreviewSource = null;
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
        final int baseRecTopMargin = (int) (14 * density);
        final int baseRecSheetBottomPadding = (int) (18 * density);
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

                ViewGroup.MarginLayoutParams recTopLp =
                        (ViewGroup.MarginLayoutParams) getBinding().layoutRecTopBar.getLayoutParams();
                recTopLp.topMargin = baseRecTopMargin + sysBars.top;
                getBinding().layoutRecTopBar.setLayoutParams(recTopLp);
            }
            View bottomControls = getBinding().layoutCameraControls;
            int extraBottom = hostedInExploreTab ? 0 : sysBars.bottom;
            bottomControls.setPadding(
                    bottomControls.getPaddingLeft(),
                    bottomControls.getPaddingTop(),
                    bottomControls.getPaddingRight(),
                    baseBottomPadding + extraBottom);

            View recSheet = getBinding().layoutRecSheet;
            recSheet.setPadding(
                    recSheet.getPaddingLeft(),
                    recSheet.getPaddingTop(),
                    recSheet.getPaddingRight(),
                    baseRecSheetBottomPadding + extraBottom);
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

        getBinding().tvCameraStatus.setOnClickListener(v -> {
            if (cameraViewModel.getCaptureState().getValue() == CaptureState.PROCESSING) {
                cameraViewModel.refreshLatestPhotoStatus();
            } else if (cameraViewModel.getCaptureState().getValue() == CaptureState.QUEUED_OFFLINE) {
                cameraViewModel.retryQueuedOfflineUploads();
            }
        });

        View.OnClickListener cancelWaitListener = v -> cameraViewModel.cancelRecognitionWait();
        getBinding().btnRecClose.setOnClickListener(cancelWaitListener);
        getBinding().btnRecCancelRetake.setOnClickListener(cancelWaitListener);
        getBinding().btnRecContinueShooting.setOnClickListener(cancelWaitListener);
        getBinding().btnRecCancelText.setOnClickListener(cancelWaitListener);
    }

    private void observeViewModel() {
        cameraViewModel.getVisitUploads().observe(getViewLifecycleOwner(), cameraViewModel::onVisitUploadsChanged);
        cameraViewModel.getCaptureState().observe(getViewLifecycleOwner(), this::renderCaptureState);
        cameraViewModel.getProcessingTimedOut().observe(getViewLifecycleOwner(), timedOut ->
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

        cameraViewModel.getRecognitionWaitState().observe(getViewLifecycleOwner(), this::renderRecognitionWaitOverlay);
        cameraViewModel.getPhotoSavedDuringWait().observe(getViewLifecycleOwner(), saved ->
                renderRecognitionWaitOverlay(cameraViewModel.getRecognitionWaitState().getValue()));
        cameraViewModel.getCapturedPreviewPath().observe(getViewLifecycleOwner(), path ->
                bindRecognitionPreviewPhoto(path, cameraViewModel.getLatestThumbnailUrl().getValue()));
        cameraViewModel.getLatestThumbnailUrl().observe(getViewLifecycleOwner(), thumbUrl -> {
            if (getBinding().imgRecPreview.getDrawable() == null) {
                bindRecognitionPreviewPhoto(cameraViewModel.getCapturedPreviewPath().getValue(), thumbUrl);
            }
        });
        cameraViewModel.getRecognitionUnknownNotice().observe(getViewLifecycleOwner(), event -> {
            if (event == null || getView() == null || !isAdded()) {
                return;
            }
            if (Boolean.TRUE.equals(event.getContentIfNotHandled())) {
                Toast.makeText(requireContext(), R.string.ai_wait_unknown_toast, Toast.LENGTH_SHORT).show();
            }
        });

        cameraViewModel.getAutoUnlockNavigation().observe(getViewLifecycleOwner(), event -> {
            if (event == null || getView() == null || !isAdded()) {
                return;
            }
            LandmarkUnlockCelebration celebration = event.getContentIfNotHandled();
            if (celebration == null) {
                return;
            }
            Fragment parent = getParentFragment();
            if (parent instanceof HeritageExploreFragment) {
                new ViewModelProvider(parent).get(VisitViewModel.class).reload();
            }
            Bundle args = new Bundle();
            args.putString(UnlockResult.ARG_DESTINATION_ID,
                    celebration.destinationId == null ? "" : celebration.destinationId);
            args.putString(UnlockResult.ARG_DESTINATION_NAME, celebration.destinationName);
            args.putString(UnlockResult.ARG_STAMP_ARTWORK_URL, celebration.stampArtworkUrl);
            args.putBoolean(UnlockResult.ARG_NEW_STAMP, celebration.newlyUnlocked);
            args.putString(UnlockedHeritageFragment.ARG_LANDMARK_ID, celebration.landmarkId);
            args.putString(UnlockedHeritageFragment.ARG_LANDMARK_NAME, celebration.landmarkName);
            args.putFloat(UnlockedHeritageFragment.ARG_CONFIDENCE, celebration.confidence);
            if (celebration.photoUri != null && !celebration.photoUri.isEmpty()) {
                args.putString(UnlockedHeritageFragment.ARG_PHOTO_URI, celebration.photoUri);
            }
            findNavControllerSafely().navigate(R.id.action_global_unlocked, args);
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
        boolean busy = safeState == CaptureState.CAPTURING;
        getBinding().btnCameraShutter.setEnabled(!busy && cameraViewModel.hasActiveVisit());

        TextView statusPill = getBinding().tvCameraStatus;
        switch (safeState) {
            case PROCESSING:
                if (Boolean.TRUE.equals(cameraViewModel.getProcessingTimedOut().getValue())) {
                    statusPill.setText(R.string.camera_status_processing_timeout);
                    statusPill.setVisibility(View.VISIBLE);
                } else {
                    statusPill.setVisibility(View.GONE);
                }
                break;
            case QUEUED_OFFLINE:
                statusPill.setText(R.string.camera_status_queued_offline);
                statusPill.setVisibility(View.VISIBLE);
                break;
            case FAILED:
                statusPill.setText(resolveErrorMessage(cameraViewModel.getStatusErrorCode().getValue()));
                statusPill.setVisibility(View.VISIBLE);
                break;
            case CAPTURING:
            case UPLOADING:
            case READY:
            case NO_ACTIVE_VISIT:
            case IDLE:
            default:
                // Keep the top camera viewfinder clean during normal capture/save states.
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

    private void renderRecognitionWaitOverlay(@Nullable RecognitionWaitState waitState) {
        if (getView() == null || !isAdded()) {
            return;
        }
        RecognitionWaitState state = waitState == null ? RecognitionWaitState.HIDDEN : waitState;
        boolean visible = state != RecognitionWaitState.HIDDEN;
        cancelWaitBackCallback.setEnabled(visible);

        View overlay = getBinding().layoutCameraRecognizing;
        if (!visible) {
            stopScannerAnimations();
            overlay.setVisibility(View.GONE);
            getBinding().layoutCameraControls.setVisibility(View.VISIBLE);
            return;
        }

        // Hide live shutter/zoom controls so they never ghost through during the fade-in.
        getBinding().layoutCameraControls.setVisibility(View.INVISIBLE);
        if (overlay.getVisibility() != View.VISIBLE) {
            overlay.setAlpha(0f);
            overlay.setVisibility(View.VISIBLE);
            overlay.animate().alpha(1f).setDuration(180L).start();
            startScannerAnimations();
        }

        bindRecognitionPreviewPhoto(
                cameraViewModel.getCapturedPreviewPath().getValue(),
                cameraViewModel.getLatestThumbnailUrl().getValue());

        String visitName = cameraViewModel.getActiveDestinationName();
        if (visitName != null && !visitName.trim().isEmpty()) {
            getBinding().tvRecVisitName.setText(visitName.trim());
            getBinding().pillRecVisitContext.setVisibility(View.VISIBLE);
        } else {
            getBinding().pillRecVisitContext.setVisibility(View.GONE);
        }

        boolean isSlow = state == RecognitionWaitState.SLOW_NETWORK;
        boolean photoSaved = state == RecognitionWaitState.ANALYZING_AI
                || Boolean.TRUE.equals(cameraViewModel.getPhotoSavedDuringWait().getValue());

        int accentColor = ContextCompat.getColor(requireContext(),
                isSlow ? R.color.warning : R.color.primary);
        int containerColor = ContextCompat.getColor(requireContext(),
                isSlow ? R.color.warning_container : R.color.primary_container);

        // Top-right live pill
        getBinding().tvRecLivePill.setText(isSlow ? R.string.ai_wait_slow_pill : R.string.ai_wait_live_pill);
        getBinding().viewRecLiveDot.setBackgroundTintList(
                ColorStateList.valueOf(isSlow ? COLOR_LIVE_DOT_SLOW : COLOR_LIVE_DOT_NORMAL));

        // Sheet header: spinner badge, eyebrow, serif title, linear progress
        getBinding().layoutRecSpinnerBadge.setBackgroundResource(
                isSlow ? R.drawable.bg_rec_spinner_badge_slow : R.drawable.bg_rec_spinner_badge);
        getBinding().progressRecRing.setIndicatorColor(accentColor);
        getBinding().ivRecBadgeIcon.setImageResource(isSlow ? R.drawable.ic_schedule : R.drawable.ic_ai_sparkle);
        getBinding().ivRecBadgeIcon.setImageTintList(ColorStateList.valueOf(accentColor));
        getBinding().tvRecEyebrow.setText(isSlow ? R.string.ai_wait_eyebrow_slow : R.string.ai_wait_eyebrow);
        getBinding().tvRecEyebrow.setTextColor(accentColor);
        getBinding().tvRecHeadline.setText(isSlow ? R.string.ai_wait_title_slow : R.string.ai_wait_title);
        getBinding().progressRecLinear.setIndicatorColor(accentColor);
        getBinding().progressRecLinear.setTrackColor(containerColor);

        if (isSlow) {
            getBinding().layoutRecNormalBlock.setVisibility(View.GONE);
            getBinding().layoutRecSlowBlock.setVisibility(View.VISIBLE);
            getBinding().tvRecSlowNotice.setText(photoSaved
                    ? R.string.ai_wait_slow_notice_saved
                    : R.string.ai_wait_slow_notice_uploading);
        } else {
            getBinding().layoutRecNormalBlock.setVisibility(View.VISIBLE);
            getBinding().layoutRecSlowBlock.setVisibility(View.GONE);

            // Step 1: photo save status
            if (photoSaved) {
                getBinding().badgeRecStep1.setBackgroundResource(R.drawable.bg_rec_step_done);
                getBinding().ivRecStep1Check.setVisibility(View.VISIBLE);
                getBinding().tvRecStep1.setText(R.string.ai_wait_step_saved);
                getBinding().badgeRecStep2.setBackgroundResource(R.drawable.bg_rec_step_active);
                getBinding().tvRecStep2.setText(R.string.ai_wait_step_matching_active);
                getBinding().tvRecStep2.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.on_surface));
            } else {
                getBinding().badgeRecStep1.setBackgroundResource(R.drawable.bg_rec_step_active);
                getBinding().ivRecStep1Check.setVisibility(View.GONE);
                getBinding().tvRecStep1.setText(R.string.ai_wait_step_saving);
                getBinding().badgeRecStep2.setBackgroundResource(R.drawable.bg_rec_step_pending);
                getBinding().tvRecStep2.setText(R.string.ai_wait_step_matching_pending);
                getBinding().tvRecStep2.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.on_surface_variant));
            }
        }
    }

    private void bindRecognitionPreviewPhoto(@Nullable String localPath, @Nullable String thumbnailUrl) {
        if (getView() == null || !isAdded()) {
            return;
        }
        if (localPath != null && !localPath.trim().isEmpty()) {
            File file = new File(localPath);
            if (file.exists() && file.length() > 0) {
                if (!localPath.equals(loadedPreviewSource)) {
                    loadedPreviewSource = localPath;
                    Glide.with(this)
                            .load(file)
                            .centerCrop()
                            .into(getBinding().imgRecPreview);
                }
                return;
            }
        }
        if (thumbnailUrl != null && !thumbnailUrl.trim().isEmpty()
                && !thumbnailUrl.equals(loadedPreviewSource)) {
            loadedPreviewSource = thumbnailUrl;
            Glide.with(this)
                    .load(thumbnailUrl)
                    .centerCrop()
                    .into(getBinding().imgRecPreview);
        }
    }

    private void startScannerAnimations() {
        stopScannerAnimations();
        if (getView() == null) {
            return;
        }
        liveDotAnimator = ObjectAnimator.ofFloat(
                getBinding().viewRecLiveDot, View.ALPHA, 1f, 0.25f);
        liveDotAnimator.setDuration(750L);
        liveDotAnimator.setRepeatCount(ValueAnimator.INFINITE);
        liveDotAnimator.setRepeatMode(ValueAnimator.REVERSE);
        liveDotAnimator.start();
    }

    private void stopScannerAnimations() {
        if (liveDotAnimator != null) {
            liveDotAnimator.cancel();
            liveDotAnimator = null;
        }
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
