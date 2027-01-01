package vn.edu.usth.hanoilens.ui.camera;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.hardware.camera2.CameraCharacteristics;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.SizeF;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.ExperimentalCamera2Interop;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.core.ZoomState;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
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
import java.util.Collections;
import java.util.List;
import java.util.Locale;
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
import vn.edu.usth.hanoilens.ui.journal.PhotoViewerFragment;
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
    private static final float SEPARATE_UW_BOUNDARY = 0.99f;
    private static final long LENS_SWITCH_COOLDOWN_MS = 450L;
    private static final long ZOOM_INDICATOR_HIDE_DELAY_MS = 1100L;
    private static final int LENS_BLUR_MAX_EDGE_PX = 120;
    private static final int LENS_BLUR_RADIUS = 4;
    private static final long LENS_TRANSITION_SETTLE_MS = 70L;
    private static final long LENS_TRANSITION_FADE_MS = 200L;
    private static final long LENS_TRANSITION_TIMEOUT_MS = 1200L;
    private static final long SHUTTER_VIBRATE_DURATION_MS = 28L;
    private static final int SHUTTER_VIBRATE_AMPLITUDE = 200;

    private CameraCaptureViewModel cameraViewModel;
    private ExecutorService cameraExecutor;
    @Nullable private ProcessCameraProvider cameraProvider;
    @Nullable private Camera boundCamera;
    @Nullable private ImageCapture imageCapture;
    @Nullable private Bitmap instantPreviewBitmap;
    @Nullable private Bitmap lensTransitionBitmap;
    @Nullable private ScaleGestureDetector scaleGestureDetector;
    @Nullable private String mainBackCameraId;
    @Nullable private String ultraWideBackCameraId;
    private boolean nativeUltraWideSupported = false;
    private boolean usingSeparateUltraWideLens = false;
    private boolean awaitingLensTransitionStream = false;
    private boolean sawStreamIdleAfterLensSwitch = false;
    private float mainBackMaxZoom = 8.0f;
    private long lastLensSwitchUptimeMs = 0L;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable hideZoomIndicatorRunnable = () -> {
        if (getView() == null) {
            return;
        }
        TextView indicator = getBinding().tvCameraZoomIndicator;
        indicator.animate()
                .alpha(0f)
                .setDuration(180L)
                .withEndAction(() -> {
                    if (getView() != null) {
                        indicator.setVisibility(View.GONE);
                    }
                })
                .start();
    };
    private final Runnable lensTransitionDismissRunnable = this::fadeOutLensTransitionOverlay;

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
        setupPinchToZoom();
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
        uiHandler.removeCallbacks(hideZoomIndicatorRunnable);
        uiHandler.removeCallbacks(lensTransitionDismissRunnable);
        if (getView() != null) {
            getBinding().viewCameraShutterFlash.animate().cancel();
            getBinding().btnCameraShutter.animate().cancel();
            getBinding().cardCameraThumbnail.animate().cancel();
            getBinding().tvCameraZoomIndicator.animate().cancel();
            getBinding().btnCameraSwitch.animate().cancel();
            getBinding().ivCameraLensTransition.animate().cancel();
            getBinding().ivCameraLensTransition.setImageDrawable(null);
        }
        instantPreviewBitmap = null;
        lensTransitionBitmap = null;
        awaitingLensTransitionStream = false;
        sawStreamIdleAfterLensSwitch = false;
        scaleGestureDetector = null;
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
            cameraProvider = null;
        }
        boundCamera = null;
        imageCapture = null;
        usingSeparateUltraWideLens = false;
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
        getBinding().btnCameraSwitch.setOnClickListener(v -> {
            v.animate().rotationBy(180f).setDuration(260L).start();
            cameraViewModel.toggleCameraLens();
        });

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
                openLatestPhotoViewer();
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
            usingSeparateUltraWideLens = false;
            updateUltraWidePillVisibility(lens);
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

        getBinding().previewCameraViewfinder.getPreviewStreamState().observe(
                getViewLifecycleOwner(),
                streamState -> {
                    if (!awaitingLensTransitionStream) {
                        return;
                    }
                    if (streamState == PreviewView.StreamState.IDLE) {
                        sawStreamIdleAfterLensSwitch = true;
                    } else if (streamState == PreviewView.StreamState.STREAMING && sawStreamIdleAfterLensSwitch) {
                        uiHandler.removeCallbacks(lensTransitionDismissRunnable);
                        uiHandler.postDelayed(lensTransitionDismissRunnable, LENS_TRANSITION_SETTLE_MS);
                    }
                });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupPinchToZoom() {
        scaleGestureDetector = new ScaleGestureDetector(
                requireContext(),
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(@NonNull ScaleGestureDetector detector) {
                        if (boundCamera == null) {
                            return false;
                        }
                        if (awaitingLensTransitionStream) {
                            return true;
                        }
                        float scaleFactor = detector.getScaleFactor();
                        if (Float.isNaN(scaleFactor) || Float.isInfinite(scaleFactor) || scaleFactor <= 0f) {
                            return false;
                        }
                        Float currentObj = cameraViewModel.getSelectedZoomRatio().getValue();
                        float current = currentObj == null ? CameraCaptureViewModel.ZOOM_DEFAULT : currentObj;
                        float minZoom = getEffectiveMinZoom();
                        float maxZoom = getEffectiveMaxZoom();
                        float target = Math.max(minZoom, Math.min(current * scaleFactor, maxZoom));

                        // Guard rapid lens bouncing across the 1.0x boundary on separate ultra-wide devices.
                        if (usesSeparateUltraWideLens()) {
                            boolean wantsUw = target < SEPARATE_UW_BOUNDARY;
                            if (wantsUw != usingSeparateUltraWideLens) {
                                long now = SystemClock.uptimeMillis();
                                if (now - lastLensSwitchUptimeMs < LENS_SWITCH_COOLDOWN_MS) {
                                    target = usingSeparateUltraWideLens ? 0.98f : CameraCaptureViewModel.ZOOM_DEFAULT;
                                } else {
                                    lastLensSwitchUptimeMs = now;
                                }
                            }
                        }

                        if (Math.abs(target - current) >= 0.01f) {
                            cameraViewModel.selectZoomRatio(target);
                        }
                        showLiveZoomIndicator(target);
                        return true;
                    }
                });

        getBinding().previewCameraViewfinder.setOnTouchListener((v, event) -> {
            if (scaleGestureDetector != null) {
                scaleGestureDetector.onTouchEvent(event);
            }
            if (event.getAction() == MotionEvent.ACTION_UP) {
                v.performClick();
            }
            return true;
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
                discoverBackCameraCapabilities(cameraProvider);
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
        if (boundCamera != null) {
            showLensTransitionBlurOverlay();
            getBinding().previewCameraViewfinder.post(this::performBindCameraUseCases);
        } else {
            performBindCameraUseCases();
        }
    }

    private void performBindCameraUseCases() {
        if (cameraProvider == null || getView() == null || !isAdded()) {
            return;
        }
        Integer desiredLensObj = cameraViewModel.getLensFacing().getValue();
        int desiredLens = desiredLensObj == null ? CameraSelector.LENS_FACING_BACK : desiredLensObj;
        Float desiredZoomObj = cameraViewModel.getSelectedZoomRatio().getValue();
        float desiredZoom = desiredZoomObj == null ? CameraCaptureViewModel.ZOOM_DEFAULT : desiredZoomObj;

        boolean bindSeparateUltraWide = desiredLens == CameraSelector.LENS_FACING_BACK
                && !nativeUltraWideSupported
                && ultraWideBackCameraId != null
                && desiredZoom < SEPARATE_UW_BOUNDARY;
        usingSeparateUltraWideLens = bindSeparateUltraWide;
        updateUltraWidePillVisibility(desiredLens);

        CameraSelector selector = bindSeparateUltraWide
                ? buildCameraIdSelector(ultraWideBackCameraId, CameraSelector.LENS_FACING_BACK)
                : (desiredLens == CameraSelector.LENS_FACING_BACK && mainBackCameraId != null)
                        ? buildCameraIdSelector(mainBackCameraId, CameraSelector.LENS_FACING_BACK)
                        : resolveAvailableSelector(cameraProvider, desiredLens);
        if (selector == null) {
            fadeOutLensTransitionOverlay();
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

            if (!bindSeparateUltraWide && desiredLens == CameraSelector.LENS_FACING_BACK) {
                ZoomState zs = boundCamera.getCameraInfo().getZoomState().getValue();
                if (zs != null && zs.getMaxZoomRatio() > 1.0f) {
                    mainBackMaxZoom = zs.getMaxZoomRatio();
                }
            }
            applyPhysicalZoom(desiredZoom);
        } catch (Exception ignored) {
            boundCamera = null;
            imageCapture = null;
            fadeOutLensTransitionOverlay();
            cameraViewModel.onCaptureFailed();
        }
    }

    private void showLensTransitionBlurOverlay() {
        if (getView() == null) {
            return;
        }
        ImageView overlay = getBinding().ivCameraLensTransition;
        if (awaitingLensTransitionStream && overlay.getVisibility() == View.VISIBLE) {
            uiHandler.removeCallbacks(lensTransitionDismissRunnable);
            uiHandler.postDelayed(lensTransitionDismissRunnable, LENS_TRANSITION_TIMEOUT_MS);
            return;
        }
        Bitmap liveFrame = getBinding().previewCameraViewfinder.getBitmap();
        if (liveFrame == null) {
            return;
        }
        Bitmap blurred = createBlurredSnapshot(liveFrame);
        if (blurred != liveFrame) {
            liveFrame.recycle();
        }
        lensTransitionBitmap = blurred;
        overlay.animate().cancel();
        overlay.setImageBitmap(blurred);
        overlay.setAlpha(1f);
        overlay.setVisibility(View.VISIBLE);

        awaitingLensTransitionStream = true;
        sawStreamIdleAfterLensSwitch = false;
        uiHandler.removeCallbacks(lensTransitionDismissRunnable);
        uiHandler.postDelayed(lensTransitionDismissRunnable, LENS_TRANSITION_TIMEOUT_MS);
    }

    private void fadeOutLensTransitionOverlay() {
        uiHandler.removeCallbacks(lensTransitionDismissRunnable);
        awaitingLensTransitionStream = false;
        sawStreamIdleAfterLensSwitch = false;
        if (getView() == null) {
            lensTransitionBitmap = null;
            return;
        }
        ImageView overlay = getBinding().ivCameraLensTransition;
        if (overlay.getVisibility() != View.VISIBLE) {
            return;
        }
        overlay.animate().cancel();
        overlay.animate()
                .alpha(0f)
                .setDuration(LENS_TRANSITION_FADE_MS)
                .withEndAction(() -> {
                    if (getView() != null) {
                        overlay.setVisibility(View.GONE);
                        overlay.setImageDrawable(null);
                    }
                    lensTransitionBitmap = null;
                })
                .start();
    }

    @NonNull
    private static Bitmap createBlurredSnapshot(@NonNull Bitmap source) {
        int srcW = source.getWidth();
        int srcH = source.getHeight();
        if (srcW <= 0 || srcH <= 0) {
            return source;
        }
        int maxEdge = Math.max(srcW, srcH);
        float scale = maxEdge > LENS_BLUR_MAX_EDGE_PX
                ? (float) LENS_BLUR_MAX_EDGE_PX / (float) maxEdge
                : 1f;
        int w = Math.max(1, Math.round(srcW * scale));
        int h = Math.max(1, Math.round(srcH * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(source, w, h, true);
        Bitmap out = scaled.isMutable()
                ? scaled
                : scaled.copy(Bitmap.Config.ARGB_8888, true);
        if (out != scaled) {
            scaled.recycle();
        }
        if (out == null) {
            return source;
        }

        int[] pixels = new int[w * h];
        int[] temp = new int[w * h];
        out.getPixels(pixels, 0, w, 0, 0, w, h);
        // Two fast separable box-blur passes produce a smooth frosted-glass transition (< 2ms).
        for (int pass = 0; pass < 2; pass++) {
            boxBlurHorizontal(pixels, temp, w, h, LENS_BLUR_RADIUS);
            boxBlurVertical(temp, pixels, w, h, LENS_BLUR_RADIUS);
        }
        out.setPixels(pixels, 0, w, 0, 0, w, h);
        return out;
    }

    private static void boxBlurHorizontal(int[] src, int[] dst, int w, int h, int radius) {
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int xStart = Math.max(0, x - radius);
                int xEnd = Math.min(w - 1, x + radius);
                int count = xEnd - xStart + 1;
                int rSum = 0;
                int gSum = 0;
                int bSum = 0;
                for (int ix = xStart; ix <= xEnd; ix++) {
                    int p = src[row + ix];
                    rSum += (p >> 16) & 0xFF;
                    gSum += (p >> 8) & 0xFF;
                    bSum += p & 0xFF;
                }
                dst[row + x] = 0xFF000000 | ((rSum / count) << 16) | ((gSum / count) << 8) | (bSum / count);
            }
        }
    }

    private static void boxBlurVertical(int[] src, int[] dst, int w, int h, int radius) {
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                int yStart = Math.max(0, y - radius);
                int yEnd = Math.min(h - 1, y + radius);
                int count = yEnd - yStart + 1;
                int rSum = 0;
                int gSum = 0;
                int bSum = 0;
                for (int iy = yStart; iy <= yEnd; iy++) {
                    int p = src[iy * w + x];
                    rSum += (p >> 16) & 0xFF;
                    gSum += (p >> 8) & 0xFF;
                    bSum += p & 0xFF;
                }
                dst[y * w + x] = 0xFF000000 | ((rSum / count) << 16) | ((gSum / count) << 8) | (bSum / count);
            }
        }
    }

    @SuppressLint("UnsafeOptInUsageError")
    @ExperimentalCamera2Interop
    private void discoverBackCameraCapabilities(@NonNull ProcessCameraProvider provider) {
        mainBackCameraId = null;
        ultraWideBackCameraId = null;
        nativeUltraWideSupported = false;
        mainBackMaxZoom = 8.0f;

        List<CameraInfo> allInfos = provider.getAvailableCameraInfos();
        CameraInfo mainBackInfo = null;
        float mainFocalLength = -1f;
        float mainFovScore = -1f;

        for (CameraInfo info : allInfos) {
            try {
                Camera2CameraInfo c2 = Camera2CameraInfo.from(info);
                Integer facing = c2.getCameraCharacteristic(CameraCharacteristics.LENS_FACING);
                if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) {
                    continue;
                }
                if (mainBackInfo == null) {
                    mainBackInfo = info;
                    mainBackCameraId = c2.getCameraId();
                    mainFocalLength = readMinFocalLength(c2);
                    mainFovScore = readHorizontalFovScore(c2, mainFocalLength);
                    ZoomState zs = info.getZoomState().getValue();
                    if (zs != null) {
                        if (zs.getMinZoomRatio() <= 0.85f) {
                            nativeUltraWideSupported = true;
                        }
                        if (zs.getMaxZoomRatio() > 1.0f) {
                            mainBackMaxZoom = zs.getMaxZoomRatio();
                        }
                    }
                    break;
                }
            } catch (Exception ignored) {
                // ignore camera info that cannot be inspected via Camera2 interop
            }
        }

        if (mainBackInfo == null || nativeUltraWideSupported) {
            return;
        }

        // On Samsung and similar OEMs, the ultra-wide lens is exposed as a separate BACK camera ID
        // with a significantly wider horizontal FOV / shorter focal length than the main lens.
        String bestUwId = null;
        float bestFovScore = mainFovScore;
        float bestFocalLength = mainFocalLength;

        for (CameraInfo info : allInfos) {
            try {
                Camera2CameraInfo c2 = Camera2CameraInfo.from(info);
                Integer facing = c2.getCameraCharacteristic(CameraCharacteristics.LENS_FACING);
                if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) {
                    continue;
                }
                String camId = c2.getCameraId();
                if (camId.equals(mainBackCameraId)) {
                    continue;
                }
                float focal = readMinFocalLength(c2);
                if (focal <= 0f) {
                    continue;
                }
                float fovScore = readHorizontalFovScore(c2, focal);
                boolean isWiderByFov = mainFovScore > 0f && fovScore > mainFovScore * 1.25f;
                boolean isWiderByFocal = mainFovScore <= 0f && mainFocalLength > 0f && focal < mainFocalLength * 0.75f;
                if (isWiderByFov && fovScore > bestFovScore) {
                    bestFovScore = fovScore;
                    bestUwId = camId;
                } else if (isWiderByFocal && (bestUwId == null || focal < bestFocalLength)) {
                    bestFocalLength = focal;
                    bestUwId = camId;
                }
            } catch (Exception ignored) {
                // skip uninspectable camera
            }
        }
        ultraWideBackCameraId = bestUwId;
    }

    @SuppressLint("UnsafeOptInUsageError")
    @ExperimentalCamera2Interop
    private static float readMinFocalLength(@NonNull Camera2CameraInfo c2) {
        float[] focals = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        if (focals == null || focals.length == 0) {
            return -1f;
        }
        float min = focals[0];
        for (float f : focals) {
            if (f > 0f && f < min) {
                min = f;
            }
        }
        return min;
    }

    @SuppressLint("UnsafeOptInUsageError")
    @ExperimentalCamera2Interop
    private static float readHorizontalFovScore(@NonNull Camera2CameraInfo c2, float focalLength) {
        if (focalLength <= 0f) {
            return -1f;
        }
        SizeF sensorSize = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        if (sensorSize == null || sensorSize.getWidth() <= 0f) {
            return -1f;
        }
        return sensorSize.getWidth() / focalLength;
    }

    @SuppressLint("UnsafeOptInUsageError")
    @ExperimentalCamera2Interop
    @NonNull
    private static CameraSelector buildCameraIdSelector(@NonNull String targetCameraId, int lensFacing) {
        return new CameraSelector.Builder()
                .requireLensFacing(lensFacing)
                .addCameraFilter(cameraInfos -> {
                    for (CameraInfo info : cameraInfos) {
                        try {
                            if (targetCameraId.equals(Camera2CameraInfo.from(info).getCameraId())) {
                                return Collections.singletonList(info);
                            }
                        } catch (Exception ignored) {
                            // continue checking
                        }
                    }
                    return cameraInfos;
                })
                .build();
    }

    private boolean usesSeparateUltraWideLens() {
        Integer lensObj = cameraViewModel.getLensFacing().getValue();
        int lens = lensObj == null ? CameraSelector.LENS_FACING_BACK : lensObj;
        return lens == CameraSelector.LENS_FACING_BACK
                && !nativeUltraWideSupported
                && ultraWideBackCameraId != null;
    }

    private void updateUltraWidePillVisibility(int lensFacing) {
        if (getView() == null) {
            return;
        }
        boolean showUw = lensFacing == CameraSelector.LENS_FACING_BACK
                && (nativeUltraWideSupported || ultraWideBackCameraId != null);
        getBinding().btnZoom05x.setVisibility(showUw ? View.VISIBLE : View.GONE);
    }

    private float getEffectiveMinZoom() {
        if (usesSeparateUltraWideLens()) {
            return CameraCaptureViewModel.ZOOM_ULTRA_WIDE;
        }
        if (boundCamera != null) {
            ZoomState zs = boundCamera.getCameraInfo().getZoomState().getValue();
            if (zs != null) {
                return zs.getMinZoomRatio();
            }
        }
        return CameraCaptureViewModel.ZOOM_DEFAULT;
    }

    private float getEffectiveMaxZoom() {
        if (usesSeparateUltraWideLens()) {
            return Math.max(CameraCaptureViewModel.ZOOM_TELE, mainBackMaxZoom);
        }
        if (boundCamera != null) {
            ZoomState zs = boundCamera.getCameraInfo().getZoomState().getValue();
            if (zs != null) {
                return zs.getMaxZoomRatio();
            }
        }
        return mainBackMaxZoom;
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
        if (cameraProvider == null) {
            return;
        }
        if (usesSeparateUltraWideLens()) {
            boolean needsUw = requestedRatio < SEPARATE_UW_BOUNDARY;
            if (needsUw != usingSeparateUltraWideLens) {
                bindCameraUseCases();
                return;
            }
        }
        applyPhysicalZoom(requestedRatio);
    }

    private void applyPhysicalZoom(float displayRatio) {
        if (boundCamera == null) {
            return;
        }
        float sensorRatio = usingSeparateUltraWideLens
                ? (displayRatio / CameraCaptureViewModel.ZOOM_ULTRA_WIDE)
                : displayRatio;
        ZoomState state = boundCamera.getCameraInfo().getZoomState().getValue();
        float clamped = sensorRatio;
        if (state != null) {
            clamped = Math.max(state.getMinZoomRatio(), Math.min(sensorRatio, state.getMaxZoomRatio()));
        }
        boundCamera.getCameraControl().setZoomRatio(clamped);
    }

    private void showLiveZoomIndicator(float ratio) {
        if (getView() == null) {
            return;
        }
        TextView indicator = getBinding().tvCameraZoomIndicator;
        indicator.setText(formatZoomLabel(ratio));
        indicator.animate().cancel();
        indicator.setAlpha(1f);
        indicator.setVisibility(View.VISIBLE);
        uiHandler.removeCallbacks(hideZoomIndicatorRunnable);
        uiHandler.postDelayed(hideZoomIndicatorRunnable, ZOOM_INDICATOR_HIDE_DELAY_MS);
    }

    @NonNull
    private static String formatZoomLabel(float ratio) {
        float rounded = Math.round(ratio * 10f) / 10f;
        if (Math.abs(rounded - Math.round(rounded)) < 0.05f) {
            return String.format(Locale.US, "%dx", Math.round(rounded));
        }
        return String.format(Locale.US, "%.1fx", rounded);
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
        boolean select05 = selectedRatio < 0.95f;
        boolean select2 = selectedRatio >= 1.85f;
        boolean select1 = !select05 && !select2;

        TextView btn05 = getBinding().btnZoom05x;
        TextView btn1 = getBinding().btnZoom1x;
        TextView btn2 = getBinding().btnZoom2x;

        btn05.setText(select05 ? formatZoomLabel(selectedRatio) : getString(R.string.camera_zoom_05x));
        btn1.setText(select1 ? formatZoomLabel(selectedRatio) : getString(R.string.camera_zoom_1x));
        btn2.setText(select2 ? formatZoomLabel(selectedRatio) : getString(R.string.camera_zoom_2x));

        styleZoomChip(btn05, select05);
        styleZoomChip(btn1, select1);
        styleZoomChip(btn2, select2);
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

    private void openLatestPhotoViewer() {
        String photoId = cameraViewModel.getLatestPhotoId().getValue();
        if (photoId == null || photoId.trim().isEmpty()) {
            return;
        }
        Bundle args = new Bundle();
        args.putString(PhotoViewerFragment.ARG_PHOTO_ID, photoId);
        if (cameraViewModel.getActiveVisitId() != null) {
            args.putString(PhotoViewerFragment.ARG_VISIT_ID, cameraViewModel.getActiveVisitId());
        }
        if (cameraViewModel.getActiveDestinationId() != null) {
            args.putString(PhotoViewerFragment.ARG_DESTINATION_ID, cameraViewModel.getActiveDestinationId());
        }
        if (cameraViewModel.getActiveDestinationName() != null) {
            args.putString(PhotoViewerFragment.ARG_DESTINATION_NAME, cameraViewModel.getActiveDestinationName());
        }
        findNavControllerSafely().navigate(R.id.nav_photo_viewer, args);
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
        triggerShutterHaptic(shutterBtn);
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

    private void triggerShutterHaptic(@NonNull View shutterBtn) {
        shutterBtn.performHapticFeedback(
                HapticFeedbackConstants.KEYBOARD_TAP,
                HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
        try {
            Vibrator vibrator = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                VibratorManager vm = (VibratorManager) requireContext()
                        .getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                if (vm != null) {
                    vibrator = vm.getDefaultVibrator();
                }
            } else {
                //noinspection deprecation
                vibrator = (Vibrator) requireContext().getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (vibrator != null && vibrator.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(
                            SHUTTER_VIBRATE_DURATION_MS,
                            SHUTTER_VIBRATE_AMPLITUDE));
                } else {
                    //noinspection deprecation
                    vibrator.vibrate(SHUTTER_VIBRATE_DURATION_MS);
                }
            }
        } catch (Exception ignored) {
            // Haptic feedback above already serves as fallback when vibration is unavailable.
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
