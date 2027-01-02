package vn.edu.usth.hanoilens.ui.journal;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.CaptionLayerDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.CropDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.StickerLayerDto;
import vn.edu.usth.hanoilens.util.ImageFilterHelper;

/**
 * Interactive non-destructive editor canvas for P35 (Task T56).
 *
 * <p>Supports:
 * <ul>
 *   <li>Live {@link ImageFilterHelper} nostalgic presets &amp; tone adjustments.</li>
 *   <li>Samsung-style interactive Crop mode with translucent 3x3 dashed grid, corner/edge handles,
 *       freeform (Custom) or locked aspect ratios, and pinch-to-zoom/pan under the crop frame.</li>
 *   <li>Draggable/scalable/rotatable sticker &amp; caption layers with on-canvas top-right
 *       delete ({@code x}) and bottom-left zoom/rotate corner handles.</li>
 *   <li>Bundled Vietnamese-capable TTF fonts matching backend {@code PhotoEditRenderer}.</li>
 * </ul>
 */
public class PhotoEditorCanvasView extends View {

    public interface OnLayerTransformListener {
        void onLayerSelected(boolean isSticker, int index);

        void onLayerRemoved(boolean isSticker, int index);

        void onStickerTransformed(int index, double nx, double ny, double scale, double rotationDeg);

        void onCaptionTransformed(int index, double nx, double ny, double scale, double rotationDeg);

        void onCropChanged(@Nullable CropDto crop, boolean enteredCustom);
    }

    private enum TouchMode {
        NONE,
        LAYER_DRAG,
        LAYER_HANDLE_ZOOM_ROTATE,
        CROP_HANDLE_DRAG,
        CROP_MOVE_OR_PAN,
        CROP_PINCH_ZOOM
    }

    private enum CropHandle {
        NONE, TL, TR, BL, BR, LEFT, TOP, RIGHT, BOTTOM
    }

    private static final float MIN_CROP_FRACTION = 0.12f;
    private static final float MAX_CROP_ZOOM = 4.0f;

    private static final Map<String, Typeface> FONT_CACHE = new ConcurrentHashMap<>();

    private Bitmap sourceBitmap;
    private String colorPreset = "";
    private float exposure = 0f;
    private float highlights = 0f;
    private float shadows = 0f;
    private float temperature = 0f;
    private float rotationDegrees = 0f;
    @Nullable
    private CropDto crop;

    // Crop mode state
    private boolean cropMode = false;
    private float lockedCropAspect = 0f; // 0 = freeform (Custom)
    private float cropZoom = 1f;
    private float cropPanX = 0f;
    private float cropPanY = 0f;
    @Nullable
    private CropDto activeCrop;
    private boolean activeCropEnteredCustom = false;

    private final List<StickerLayerDto> stickers = new ArrayList<>();
    private final List<CaptionLayerDto> captions = new ArrayList<>();
    private final Map<String, Bitmap> stickerBitmaps = new HashMap<>();

    private boolean selectedIsSticker = false;
    private int selectedIndex = -1;

    private final RectF baseImageRect = new RectF();
    private final RectF displayedImageRect = new RectF();
    private final Matrix drawMatrix = new Matrix();

    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint scrimPaint = new Paint();
    private final Paint cropBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cropGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cropBracketPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cropRatioBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cropRatioStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cropRatioTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectionBoxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleDeleteFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleZoomFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleIconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint captionTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint captionShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint captionBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stampFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stampStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stickerTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private OnLayerTransformListener listener;

    // Touch gesture tracking
    private TouchMode touchMode = TouchMode.NONE;
    private CropHandle activeCropHandle = CropHandle.NONE;
    private float lastTouchX;
    private float lastTouchY;
    private float initialPinchDist;
    private float initialPinchAngle;
    private float initialPinchMidX;
    private float initialPinchMidY;
    private float gestureStartZoom = 1f;
    private float gestureStartPanX = 0f;
    private float gestureStartPanY = 0f;
    private final RectF gestureStartViewCrop = new RectF();

    private float handleCenterX;
    private float handleCenterY;
    private float handleStartDist;
    private float handleStartAngle;
    private double gestureStartScale = 1.0;
    private double gestureStartRotation = 0.0;
    private double activeNx;
    private double activeNy;
    private double activeScale = 1.0;
    private double activeRotation = 0.0;
    private boolean multiTouchGesture = false;

    private final float density;

    public PhotoEditorCanvasView(@NonNull Context context) {
        this(context, null);
    }

    public PhotoEditorCanvasView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public PhotoEditorCanvasView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float d = 2.5f;
        try {
            if (getResources() != null && getResources().getDisplayMetrics() != null
                    && getResources().getDisplayMetrics().density > 0f) {
                d = getResources().getDisplayMetrics().density;
            }
        } catch (Exception ignored) {
            // Pure JVM unit test fallback
        }
        this.density = d;

        scrimPaint.setColor(Color.argb(150, 20, 16, 14));

        cropBorderPaint.setStyle(Paint.Style.STROKE);
        cropBorderPaint.setColor(Color.WHITE);
        cropBorderPaint.setStrokeWidth(2f * density);

        cropGridPaint.setStyle(Paint.Style.STROKE);
        cropGridPaint.setColor(Color.argb(165, 255, 255, 255));
        cropGridPaint.setStrokeWidth(1.2f * density);
        cropGridPaint.setPathEffect(new DashPathEffect(new float[]{6f * density, 5f * density}, 0f));

        cropBracketPaint.setStyle(Paint.Style.STROKE);
        cropBracketPaint.setColor(Color.WHITE);
        cropBracketPaint.setStrokeWidth(3.5f * density);
        cropBracketPaint.setStrokeCap(Paint.Cap.ROUND);

        cropRatioBgPaint.setStyle(Paint.Style.FILL);
        cropRatioBgPaint.setColor(Color.argb(195, 24, 20, 17));

        cropRatioStrokePaint.setStyle(Paint.Style.STROKE);
        cropRatioStrokePaint.setColor(Color.argb(210, 242, 184, 92));
        cropRatioStrokePaint.setStrokeWidth(1.2f * density);

        cropRatioTextPaint.setTextAlign(Paint.Align.CENTER);
        cropRatioTextPaint.setTextSize(12f * density);
        cropRatioTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));

        selectionBoxPaint.setStyle(Paint.Style.STROKE);
        selectionBoxPaint.setColor(Color.WHITE);
        selectionBoxPaint.setStrokeWidth(1.8f * density);
        selectionBoxPaint.setPathEffect(new DashPathEffect(new float[]{7f * density, 5f * density}, 0f));

        handleDeleteFillPaint.setStyle(Paint.Style.FILL);
        handleDeleteFillPaint.setColor(Color.parseColor("#B3261E"));

        handleZoomFillPaint.setStyle(Paint.Style.FILL);
        handleZoomFillPaint.setColor(Color.parseColor("#1F1B17"));

        handleStrokePaint.setStyle(Paint.Style.STROKE);
        handleStrokePaint.setColor(Color.WHITE);
        handleStrokePaint.setStrokeWidth(1.8f * density);

        handleIconPaint.setStyle(Paint.Style.STROKE);
        handleIconPaint.setColor(Color.WHITE);
        handleIconPaint.setStrokeWidth(2f * density);
        handleIconPaint.setStrokeCap(Paint.Cap.ROUND);
        handleIconPaint.setStrokeJoin(Paint.Join.ROUND);

        captionTextPaint.setTextAlign(Paint.Align.CENTER);
        captionShadowPaint.setTextAlign(Paint.Align.CENTER);
        captionShadowPaint.setColor(Color.argb(135, 0, 0, 0));

        stampFillPaint.setColor(Color.parseColor("#FFF8E7"));
        stampStrokePaint.setStyle(Paint.Style.STROKE);
        stampStrokePaint.setColor(Color.parseColor("#A63A2A"));
        stampStrokePaint.setStrokeWidth(2f * density);
        stampStrokePaint.setPathEffect(new DashPathEffect(new float[]{4f * density, 3f * density}, 0f));

        stickerTextPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setOnLayerTransformListener(@Nullable OnLayerTransformListener listener) {
        this.listener = listener;
    }

    public void setBitmap(@Nullable Bitmap bitmap) {
        this.sourceBitmap = bitmap;
        computeImageRect();
        invalidate();
    }

    public void putStickerBitmap(@NonNull String stickerId, @NonNull Bitmap bitmap) {
        stickerBitmaps.put(stickerId, bitmap);
        invalidate();
    }

    public void setCropMode(boolean enabled) {
        if (this.cropMode == enabled) return;
        this.cropMode = enabled;
        if (!enabled) {
            cropZoom = 1f;
            cropPanX = 0f;
            cropPanY = 0f;
            activeCrop = null;
            computeImageRect();
        }
        invalidate();
    }

    /** Sets locked crop aspect ratio ({@code 0f} = freeform Custom). */
    public void setCropAspectRatio(float aspectRatio) {
        this.lockedCropAspect = Math.max(0f, aspectRatio);
    }

    public void resetCropViewport() {
        cropZoom = 1f;
        cropPanX = 0f;
        cropPanY = 0f;
        activeCrop = null;
        lockedCropAspect = 0f;
        computeImageRect();
        invalidate();
    }

    public void updateState(
            @Nullable String colorPreset,
            float exposure,
            float highlights,
            float shadows,
            float temperature,
            float rotationDegrees,
            @Nullable CropDto crop,
            @NonNull List<StickerLayerDto> newStickers,
            @NonNull List<CaptionLayerDto> newCaptions,
            boolean selectedIsSticker,
            int selectedIndex) {
        this.colorPreset = colorPreset == null ? "" : colorPreset;
        this.exposure = exposure;
        this.highlights = highlights;
        this.shadows = shadows;
        this.temperature = temperature;
        if (Math.abs(this.rotationDegrees - rotationDegrees) > 0.01f) {
            cropZoom = 1f;
            cropPanX = 0f;
            cropPanY = 0f;
        }
        this.rotationDegrees = rotationDegrees;
        this.crop = crop;
        this.stickers.clear();
        this.stickers.addAll(newStickers);
        this.captions.clear();
        this.captions.addAll(newCaptions);
        this.selectedIsSticker = selectedIsSticker;
        this.selectedIndex = selectedIndex;

        bitmapPaint.setColorFilter(ImageFilterHelper.buildColorFilter(
                this.colorPreset, this.exposure, this.highlights, this.shadows, this.temperature));
        computeImageRect();
        invalidate();
    }

    /** Pure coordinate conversion helper: view pixel (vx, vy) -> normalized [0..1] in imageRect. */
    @NonNull
    public static float[] viewToNormalized(float vx, float vy, @NonNull RectF imageRect) {
        return viewToNormalized(vx, vy, imageRect.left, imageRect.top, imageRect.width(), imageRect.height());
    }

    /** Pure primitive coordinate conversion (JVM-testable without Android RectF stubs). */
    @NonNull
    public static float[] viewToNormalized(
            float vx, float vy, float rectLeft, float rectTop, float rectWidth, float rectHeight) {
        if (rectWidth <= 0f || rectHeight <= 0f) {
            return new float[]{0.5f, 0.5f};
        }
        float nx = Math.max(0f, Math.min(1f, (vx - rectLeft) / rectWidth));
        float ny = Math.max(0f, Math.min(1f, (vy - rectTop) / rectHeight));
        return new float[]{nx, ny};
    }

    /** Pure coordinate conversion helper: normalized [0..1] -> view pixel (vx, vy) in imageRect. */
    @NonNull
    public static float[] normalizedToView(float nx, float ny, @NonNull RectF imageRect) {
        return normalizedToView(nx, ny, imageRect.left, imageRect.top, imageRect.width(), imageRect.height());
    }

    /** Pure primitive coordinate conversion (JVM-testable without Android RectF stubs). */
    @NonNull
    public static float[] normalizedToView(
            float nx, float ny, float rectLeft, float rectTop, float rectWidth, float rectHeight) {
        float vx = rectLeft + Math.max(0f, Math.min(1f, nx)) * rectWidth;
        float vy = rectTop + Math.max(0f, Math.min(1f, ny)) * rectHeight;
        return new float[]{vx, vy};
    }

    /** Loads and caches bundled Vietnamese-capable TTF fonts matching backend PhotoEditRenderer. */
    @NonNull
    public static Typeface resolveFontTypeface(@Nullable Context context, @Nullable String fontId) {
        String key = (fontId == null || fontId.trim().isEmpty()) ? "fnt_handwriting_brush" : fontId.trim();
        Typeface cached = FONT_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        String assetPath = fontAssetPathFor(key);
        if (context != null && assetPath != null) {
            try {
                Typeface loaded = Typeface.createFromAsset(context.getAssets(), assetPath);
                if (loaded != null) {
                    FONT_CACHE.put(key, loaded);
                    return loaded;
                }
            } catch (Exception ignored) {
                // Fall back to system typeface when running in JVM unit tests.
            }
        }
        return fallbackTypefaceFor(key);
    }

    @Nullable
    private static String fontAssetPathFor(@NonNull String fontId) {
        switch (fontId) {
            case "fnt_handwriting_brush":
                return "fonts/Pacifico-Regular.ttf";
            case "fnt_handwriting_pen":
                return "fonts/PatrickHand-Regular.ttf";
            case "fnt_sans_clean":
                return "fonts/DroidSans.ttf";
            case "fnt_heritage_serif":
                return "fonts/DroidSerif-Bold.ttf";
            case "fnt_postmark_mono":
                return "fonts/JetBrainsMono-Regular.ttf";
            default:
                return null;
        }
    }

    @NonNull
    private static Typeface fallbackTypefaceFor(@NonNull String fontId) {
        if ("fnt_postmark_mono".equals(fontId)) {
            return Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
        }
        if ("fnt_sans_clean".equals(fontId)) {
            return Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL);
        }
        if ("fnt_heritage_serif".equals(fontId)) {
            return Typeface.create(Typeface.SERIF, Typeface.BOLD);
        }
        return Typeface.create(Typeface.SERIF, Typeface.ITALIC);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        computeImageRect();
    }

    private void computeImageRect() {
        baseImageRect.setEmpty();
        displayedImageRect.setEmpty();
        if (sourceBitmap == null || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        float pad = 12f * density;
        float vw = Math.max(1f, getWidth() - pad * 2f);
        float vh = Math.max(1f, getHeight() - pad * 2f);
        boolean swapped = Math.abs(Math.round(rotationDegrees) % 180) == 90;
        float bw = swapped ? sourceBitmap.getHeight() : sourceBitmap.getWidth();
        float bh = swapped ? sourceBitmap.getWidth() : sourceBitmap.getHeight();
        if (bw <= 0 || bh <= 0) {
            return;
        }
        float baseScale = Math.min(vw / bw, vh / bh);
        float baseW = bw * baseScale;
        float baseH = bh * baseScale;
        float baseLeft = (getWidth() - baseW) / 2f;
        float baseTop = (getHeight() - baseH) / 2f;
        baseImageRect.set(baseLeft, baseTop, baseLeft + baseW, baseTop + baseH);

        float effectiveZoom = cropMode ? Math.max(1f, Math.min(MAX_CROP_ZOOM, cropZoom)) : 1f;
        float drawW = baseW * effectiveZoom;
        float drawH = baseH * effectiveZoom;

        float maxPanX = Math.max(0f, (drawW - baseW) / 2f);
        float maxPanY = Math.max(0f, (drawH - baseH) / 2f);
        cropPanX = Math.max(-maxPanX, Math.min(maxPanX, cropPanX));
        cropPanY = Math.max(-maxPanY, Math.min(maxPanY, cropPanY));

        float cx = baseImageRect.centerX() + (cropMode ? cropPanX : 0f);
        float cy = baseImageRect.centerY() + (cropMode ? cropPanY : 0f);
        displayedImageRect.set(cx - drawW / 2f, cy - drawH / 2f, cx + drawW / 2f, cy + drawH / 2f);

        float totalScale = baseScale * effectiveZoom;
        drawMatrix.reset();
        drawMatrix.postTranslate(-sourceBitmap.getWidth() / 2f, -sourceBitmap.getHeight() / 2f);
        drawMatrix.postRotate(rotationDegrees);
        drawMatrix.postScale(totalScale, totalScale);
        drawMatrix.postTranslate(displayedImageRect.centerX(), displayedImageRect.centerY());
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (sourceBitmap == null || displayedImageRect.isEmpty()) {
            return;
        }

        // Clip bitmap inside the base frame when zoomed in Crop mode so it resembles Samsung Gallery
        int clipSave = canvas.save();
        if (cropMode && cropZoom > 1.001f) {
            canvas.clipRect(baseImageRect);
        }
        canvas.drawBitmap(sourceBitmap, drawMatrix, bitmapPaint);

        // Draw stickers
        for (int i = 0; i < stickers.size(); i++) {
            StickerLayerDto s = stickers.get(i);
            boolean isActive = (touchMode == TouchMode.LAYER_DRAG || touchMode == TouchMode.LAYER_HANDLE_ZOOM_ROTATE)
                    && selectedIsSticker && selectedIndex == i;
            double nx = isActive ? activeNx : s.x;
            double ny = isActive ? activeNy : s.y;
            double sc = isActive ? activeScale : s.scale;
            double rot = isActive ? activeRotation : s.rotationDegrees;
            drawStickerLayer(canvas, s, nx, ny, sc, rot, !cropMode && selectedIsSticker && selectedIndex == i);
        }

        // Draw captions
        for (int i = 0; i < captions.size(); i++) {
            CaptionLayerDto c = captions.get(i);
            boolean isActive = (touchMode == TouchMode.LAYER_DRAG || touchMode == TouchMode.LAYER_HANDLE_ZOOM_ROTATE)
                    && !selectedIsSticker && selectedIndex == i;
            double nx = isActive ? activeNx : c.x;
            double ny = isActive ? activeNy : c.y;
            double sc = isActive ? activeScale : c.scale;
            double rot = isActive ? activeRotation : c.rotationDegrees;
            drawCaptionLayer(canvas, c, nx, ny, sc, rot, !cropMode && !selectedIsSticker && selectedIndex == i);
        }

        canvas.restoreToCount(clipSave);

        CropDto effectiveCrop = activeCrop != null ? activeCrop : crop;
        if (cropMode || effectiveCrop != null) {
            drawCropOverlay(canvas, effectiveCrop);
        }
    }

    @NonNull
    private RectF computeCropViewRect(@Nullable CropDto c) {
        if (c == null) {
            return new RectF(baseImageRect);
        }
        float left = displayedImageRect.left + (float) c.x * displayedImageRect.width();
        float top = displayedImageRect.top + (float) c.y * displayedImageRect.height();
        float right = left + (float) c.width * displayedImageRect.width();
        float bottom = top + (float) c.height * displayedImageRect.height();
        return new RectF(
                Math.max(baseImageRect.left, left),
                Math.max(baseImageRect.top, top),
                Math.min(baseImageRect.right, right),
                Math.min(baseImageRect.bottom, bottom));
    }

    @NonNull
    private CropDto viewRectToCropDto(@NonNull RectF viewCrop) {
        float w = Math.max(1f, displayedImageRect.width());
        float h = Math.max(1f, displayedImageRect.height());
        double nx = Math.max(0.0, Math.min(0.99, (viewCrop.left - displayedImageRect.left) / w));
        double ny = Math.max(0.0, Math.min(0.99, (viewCrop.top - displayedImageRect.top) / h));
        double nw = Math.max(0.01, Math.min(1.0 - nx, viewCrop.width() / w));
        double nh = Math.max(0.01, Math.min(1.0 - ny, viewCrop.height() / h));
        return new CropDto(nx, ny, nw, nh);
    }

    private void drawCropOverlay(@NonNull Canvas canvas, @Nullable CropDto effectiveCrop) {
        RectF cropRect = computeCropViewRect(effectiveCrop);
        RectF outer = cropMode ? baseImageRect : displayedImageRect;

        // Dim 4 outside regions around crop frame
        canvas.drawRect(outer.left, outer.top, outer.right, cropRect.top, scrimPaint);
        canvas.drawRect(outer.left, cropRect.bottom, outer.right, outer.bottom, scrimPaint);
        canvas.drawRect(outer.left, cropRect.top, cropRect.left, cropRect.bottom, scrimPaint);
        canvas.drawRect(cropRect.right, cropRect.top, outer.right, cropRect.bottom, scrimPaint);

        // 3x3 translucent dashed rule-of-thirds grid inside crop frame
        float thirdW = cropRect.width() / 3f;
        float thirdH = cropRect.height() / 3f;
        for (int i = 1; i <= 2; i++) {
            float vx = cropRect.left + thirdW * i;
            canvas.drawLine(vx, cropRect.top, vx, cropRect.bottom, cropGridPaint);
            float hy = cropRect.top + thirdH * i;
            canvas.drawLine(cropRect.left, hy, cropRect.right, hy, cropGridPaint);
        }

        // Crisp white outer border
        canvas.drawRect(cropRect, cropBorderPaint);

        // Samsung-style bold L-shaped corner brackets & edge midpoint bars in Crop mode
        if (cropMode) {
            float len = Math.min(18f * density, Math.min(cropRect.width(), cropRect.height()) * 0.25f);
            // Top-left
            canvas.drawLine(cropRect.left, cropRect.top, cropRect.left + len, cropRect.top, cropBracketPaint);
            canvas.drawLine(cropRect.left, cropRect.top, cropRect.left, cropRect.top + len, cropBracketPaint);
            // Top-right
            canvas.drawLine(cropRect.right, cropRect.top, cropRect.right - len, cropRect.top, cropBracketPaint);
            canvas.drawLine(cropRect.right, cropRect.top, cropRect.right, cropRect.top + len, cropBracketPaint);
            // Bottom-left
            canvas.drawLine(cropRect.left, cropRect.bottom, cropRect.left + len, cropRect.bottom, cropBracketPaint);
            canvas.drawLine(cropRect.left, cropRect.bottom, cropRect.left, cropRect.bottom - len, cropBracketPaint);
            // Bottom-right
            canvas.drawLine(cropRect.right, cropRect.bottom, cropRect.right - len, cropRect.bottom, cropBracketPaint);
            canvas.drawLine(cropRect.right, cropRect.bottom, cropRect.right, cropRect.bottom - len, cropBracketPaint);

            // Edge midpoint bars
            float midLen = len * 0.55f;
            float midX = cropRect.centerX();
            float midY = cropRect.centerY();
            canvas.drawLine(midX - midLen, cropRect.top, midX + midLen, cropRect.top, cropBracketPaint);
            canvas.drawLine(midX - midLen, cropRect.bottom, midX + midLen, cropRect.bottom, cropBracketPaint);
            canvas.drawLine(cropRect.left, midY - midLen, cropRect.left, midY + midLen, cropBracketPaint);
            canvas.drawLine(cropRect.right, midY - midLen, cropRect.right, midY + midLen, cropBracketPaint);

            // Live ratio pill right above the crop frame
            drawCropAspectBadge(canvas, cropRect);
        }
    }

    /** Formats a live crop aspect ratio, snapping display label when matching a standard ratio. */
    @NonNull
    public static String formatCropAspectLabel(float ratio) {
        String standard = matchStandardAspectLabel(ratio);
        if (standard != null) {
            return standard;
        }
        if (ratio >= 1f) {
            return String.format(java.util.Locale.ROOT, "%.2f:1", ratio);
        }
        return String.format(java.util.Locale.ROOT, "1:%.2f", 1f / Math.max(0.01f, ratio));
    }

    @Nullable
    public static String matchStandardAspectLabel(float ratio) {
        final float tol = 0.025f;
        if (Math.abs(ratio - 1f) <= tol) return "1:1";
        if (Math.abs(ratio - (4f / 3f)) <= tol) return "4:3";
        if (Math.abs(ratio - (3f / 4f)) <= tol) return "3:4";
        if (Math.abs(ratio - 1.5f) <= tol) return "3:2";
        if (Math.abs(ratio - (2f / 3f)) <= tol) return "2:3";
        if (Math.abs(ratio - (16f / 9f)) <= tol) return "16:9";
        if (Math.abs(ratio - (9f / 16f)) <= tol) return "9:16";
        if (Math.abs(ratio - 1.25f) <= tol) return "5:4";
        if (Math.abs(ratio - 0.8f) <= tol) return "4:5";
        return null;
    }

    private void drawCropAspectBadge(@NonNull Canvas canvas, @NonNull RectF cropRect) {
        float ratio = cropRect.width() / Math.max(1f, cropRect.height());
        String standard = matchStandardAspectLabel(ratio);
        String label = formatCropAspectLabel(ratio);

        cropRatioTextPaint.setColor(standard != null ? Color.rgb(242, 184, 92) : Color.WHITE);
        float textW = cropRatioTextPaint.measureText(label);
        Paint.FontMetrics fm = cropRatioTextPaint.getFontMetrics();
        float textH = fm.descent - fm.ascent;
        float padX = 10f * density;
        float padY = 4f * density;
        float pillW = textW + padX * 2f;
        float pillH = textH + padY * 2f;
        float margin = 8f * density;

        float cx = cropRect.centerX();
        float pillBottom = cropRect.top - margin;
        float pillTop = pillBottom - pillH;
        // If crop frame touches the top of the canvas, keep the pill cleanly visible right inside top edge
        if (pillTop < 4f * density) {
            pillTop = cropRect.top + margin;
            pillBottom = pillTop + pillH;
        }
        RectF pill = new RectF(cx - pillW / 2f, pillTop, cx + pillW / 2f, pillBottom);
        float radius = pillH / 2f;
        canvas.drawRoundRect(pill, radius, radius, cropRatioBgPaint);
        if (standard != null) {
            canvas.drawRoundRect(pill, radius, radius, cropRatioStrokePaint);
        }
        float baseline = pill.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(label, pill.centerX(), baseline, cropRatioTextPaint);
    }

    private float computeStickerHalfSize(double scale) {
        float baseSize = Math.min(displayedImageRect.width(), displayedImageRect.height()) * 0.24f;
        return (float) (baseSize * scale / 2.0);
    }

    private void computeCaptionHalfBounds(@NonNull CaptionLayerDto caption, double scale, @NonNull float[] outHalfWH) {
        float textSize = (float) (Math.max(26f, displayedImageRect.width() * 0.068f) * scale);
        Typeface tf = resolveFontTypeface(getContext(), caption.fontId);
        captionTextPaint.setTypeface(tf);
        captionTextPaint.setTextSize(textSize);
        float textWidth = captionTextPaint.measureText(caption.text);
        if (caption.backgroundColor != null && !caption.backgroundColor.trim().isEmpty()) {
            Paint.FontMetrics fm = captionTextPaint.getFontMetrics();
            float textHeight = fm.descent - fm.ascent;
            float padX = Math.max(8f * density, textSize * 0.42f);
            float padY = Math.max(5f * density, textSize * 0.24f);
            outHalfWH[0] = Math.max(28f * density, textWidth / 2f + padX + 4f * density);
            outHalfWH[1] = Math.max(18f * density, textHeight / 2f + padY + 4f * density);
        } else {
            outHalfWH[0] = Math.max(28f * density, textWidth / 2f + 12f * density);
            outHalfWH[1] = Math.max(18f * density, textSize * 0.72f);
        }
    }

    private void drawStickerLayer(
            @NonNull Canvas canvas,
            @NonNull StickerLayerDto sticker,
            double nx,
            double ny,
            double scale,
            double rotDeg,
            boolean selected) {
        float[] pos = normalizedToView((float) nx, (float) ny, displayedImageRect);
        float half = computeStickerHalfSize(scale);

        canvas.save();
        canvas.translate(pos[0], pos[1]);
        canvas.rotate((float) rotDeg);

        RectF box = new RectF(-half, -half, half, half);
        Bitmap bmp = stickerBitmaps.get(sticker.stickerId);
        if (bmp != null) {
            canvas.drawBitmap(bmp, null, box, null);
            if (sticker.text != null && !sticker.text.trim().isEmpty()) {
                drawCenteredStickerText(canvas, sticker.stickerId, sticker.text.trim(), half * 2f);
            }
        } else {
            canvas.drawRoundRect(box, 10f, 10f, stampFillPaint);
            canvas.drawRoundRect(box, 10f, 10f, stampStrokePaint);
            String label = sticker.text != null ? sticker.text : shortStickerLabel(sticker.stickerId);
            drawCenteredStickerText(canvas, sticker.stickerId, label, half * 2f);
        }

        if (selected) {
            float pad = 5f * density;
            RectF sel = new RectF(box.left - pad, box.top - pad, box.right + pad, box.bottom + pad);
            drawSelectionBoxAndHandles(canvas, sel);
        }
        canvas.restore();
    }

    /** Renders sticker text centered inside the sticker frame matching backend PhotoEditRenderer. */
    private void drawCenteredStickerText(
            @NonNull Canvas canvas,
            @NonNull String stickerId,
            @NonNull String text,
            float drawSize) {
        boolean isDate = "stk_date".equals(stickerId);
        Typeface tf = resolveFontTypeface(getContext(), isDate ? "fnt_postmark_mono" : "fnt_heritage_serif");
        stickerTextPaint.setTypeface(tf);
        stickerTextPaint.setColor(isDate ? Color.parseColor("#F5E8CD") : Color.parseColor("#A52020"));

        float fontSize = Math.max(10f * density, drawSize * 0.135f);
        stickerTextPaint.setTextSize(fontSize);
        float maxW = drawSize * 0.80f;
        float measured = stickerTextPaint.measureText(text);
        if (measured > maxW && measured > 0f) {
            fontSize = Math.max(8f * density, fontSize * (maxW / measured));
            stickerTextPaint.setTextSize(fontSize);
        }
        Paint.FontMetrics fm = stickerTextPaint.getFontMetrics();
        float baselineY = -(fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, 0f, baselineY, stickerTextPaint);
    }

    private void drawCaptionLayer(
            @NonNull Canvas canvas,
            @NonNull CaptionLayerDto caption,
            double nx,
            double ny,
            double scale,
            double rotDeg,
            boolean selected) {
        float[] pos = normalizedToView((float) nx, (float) ny, displayedImageRect);
        float textSize = (float) (Math.max(26f, displayedImageRect.width() * 0.068f) * scale);
        Typeface tf = resolveFontTypeface(getContext(), caption.fontId);
        captionTextPaint.setTypeface(tf);
        captionTextPaint.setTextSize(textSize);
        try {
            captionTextPaint.setColor(Color.parseColor(caption.color));
        } catch (IllegalArgumentException ignored) {
            captionTextPaint.setColor(Color.parseColor("#FFF8F1"));
        }
        captionShadowPaint.setTypeface(tf);
        captionShadowPaint.setTextSize(textSize);

        float[] halfWH = new float[2];
        computeCaptionHalfBounds(caption, scale, halfWH);
        float halfW = halfWH[0];
        float halfH = halfWH[1];

        canvas.save();
        canvas.translate(pos[0], pos[1]);
        canvas.rotate((float) rotDeg);
        Paint.FontMetrics fm = captionTextPaint.getFontMetrics();
        float baseline = -(fm.ascent + fm.descent) / 2f;

        boolean hasBg = caption.backgroundColor != null && !caption.backgroundColor.trim().isEmpty();
        if (hasBg) {
            int parsedBg;
            try {
                parsedBg = Color.parseColor(caption.backgroundColor.trim());
            } catch (IllegalArgumentException ignored) {
                parsedBg = Color.parseColor("#1F1B17");
            }
            captionBgPaint.setStyle(Paint.Style.FILL);
            captionBgPaint.setColor(Color.argb(242, Color.red(parsedBg), Color.green(parsedBg), Color.blue(parsedBg)));
            float textWidth = captionTextPaint.measureText(caption.text);
            float textHeight = fm.descent - fm.ascent;
            float padX = Math.max(8f * density, textSize * 0.42f);
            float padY = Math.max(5f * density, textSize * 0.24f);
            float cornerRadius = Math.max(6f * density, textSize * 0.28f);
            RectF bgRect = new RectF(
                    -textWidth / 2f - padX,
                    -textHeight / 2f - padY,
                    textWidth / 2f + padX,
                    textHeight / 2f + padY);
            canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, captionBgPaint);
        } else {
            canvas.drawText(caption.text, 2f, baseline + 2f, captionShadowPaint);
        }
        canvas.drawText(caption.text, 0f, baseline, captionTextPaint);

        if (selected) {
            drawSelectionBoxAndHandles(canvas, new RectF(-halfW, -halfH, halfW, halfH));
        }
        canvas.restore();
    }

    /**
     * Draws dashed selection frame with:
     * - Top-right crimson {@code x} delete handle
     * - Bottom-left dark diagonal-arrow zoom/rotate handle
     */
    private void drawSelectionBoxAndHandles(@NonNull Canvas canvas, @NonNull RectF sel) {
        canvas.drawRect(sel, selectionBoxPaint);

        float r = 12f * density;
        float iconR = 4.6f * density;

        // Top-right: Delete (x) badge
        float dx = sel.right;
        float dy = sel.top;
        canvas.drawCircle(dx, dy, r, handleDeleteFillPaint);
        canvas.drawCircle(dx, dy, r, handleStrokePaint);
        canvas.drawLine(dx - iconR, dy - iconR, dx + iconR, dy + iconR, handleIconPaint);
        canvas.drawLine(dx + iconR, dy - iconR, dx - iconR, dy + iconR, handleIconPaint);

        // Bottom-left: Zoom/Rotate diagonal double-arrow badge
        float zx = sel.left;
        float zy = sel.bottom;
        canvas.drawCircle(zx, zy, r, handleZoomFillPaint);
        canvas.drawCircle(zx, zy, r, handleStrokePaint);
        // Diagonal line from bottom-left to top-right inside circle
        canvas.drawLine(zx - iconR, zy + iconR, zx + iconR, zy - iconR, handleIconPaint);
        float head = 3.2f * density;
        // Top-right arrowhead
        canvas.drawLine(zx + iconR, zy - iconR, zx + iconR - head, zy - iconR, handleIconPaint);
        canvas.drawLine(zx + iconR, zy - iconR, zx + iconR, zy - iconR + head, handleIconPaint);
        // Bottom-left arrowhead
        canvas.drawLine(zx - iconR, zy + iconR, zx - iconR + head, zy + iconR, handleIconPaint);
        canvas.drawLine(zx - iconR, zy + iconR, zx - iconR, zy + iconR - head, handleIconPaint);
    }

    private boolean computeSelectedHandleWorldPoints(
            @NonNull float[] outCenter,
            @NonNull float[] outDeleteHandle,
            @NonNull float[] outZoomHandle) {
        if (selectedIndex < 0) return false;
        double nx, ny, scale, rotDeg;
        float halfW, halfH;
        if (selectedIsSticker && selectedIndex < stickers.size()) {
            StickerLayerDto s = stickers.get(selectedIndex);
            nx = s.x;
            ny = s.y;
            scale = s.scale;
            rotDeg = s.rotationDegrees;
            float pad = 5f * density;
            float h = computeStickerHalfSize(scale) + pad;
            halfW = h;
            halfH = h;
        } else if (!selectedIsSticker && selectedIndex < captions.size()) {
            CaptionLayerDto c = captions.get(selectedIndex);
            nx = c.x;
            ny = c.y;
            scale = c.scale;
            rotDeg = c.rotationDegrees;
            float[] wh = new float[2];
            computeCaptionHalfBounds(c, scale, wh);
            halfW = wh[0];
            halfH = wh[1];
        } else {
            return false;
        }

        float[] center = normalizedToView((float) nx, (float) ny, displayedImageRect);
        outCenter[0] = center[0];
        outCenter[1] = center[1];

        double rad = Math.toRadians(rotDeg);
        float cos = (float) Math.cos(rad);
        float sin = (float) Math.sin(rad);

        // Top-right local (halfW, -halfH)
        outDeleteHandle[0] = center[0] + halfW * cos - (-halfH) * sin;
        outDeleteHandle[1] = center[1] + halfW * sin + (-halfH) * cos;

        // Bottom-left local (-halfW, halfH)
        outZoomHandle[0] = center[0] + (-halfW) * cos - halfH * sin;
        outZoomHandle[1] = center[1] + (-halfW) * sin + halfH * cos;
        return true;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(@NonNull MotionEvent event) {
        if (displayedImageRect.isEmpty()) {
            return false;
        }
        if (cropMode) {
            return handleCropTouchEvent(event);
        }
        return handleLayerTouchEvent(event);
    }

    // ---- Crop Mode Touch Handling (Samsung-style corners/edges + pan + pinch-zoom) ----

    private boolean handleCropTouchEvent(@NonNull MotionEvent event) {
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                float tx = event.getX();
                float ty = event.getY();
                lastTouchX = tx;
                lastTouchY = ty;
                activeCrop = crop != null ? crop : new CropDto(0.0, 0.0, 1.0, 1.0);
                activeCropEnteredCustom = false;
                RectF viewCrop = computeCropViewRect(activeCrop);
                gestureStartViewCrop.set(viewCrop);

                CropHandle handle = hitTestCropHandle(tx, ty, viewCrop);
                if (handle != CropHandle.NONE) {
                    activeCropHandle = handle;
                    touchMode = TouchMode.CROP_HANDLE_DRAG;
                    return true;
                }
                if (viewCrop.contains(tx, ty) || baseImageRect.contains(tx, ty)) {
                    touchMode = TouchMode.CROP_MOVE_OR_PAN;
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (event.getPointerCount() >= 2) {
                    touchMode = TouchMode.CROP_PINCH_ZOOM;
                    initialPinchDist = Math.max(10f, pointerDistance(event));
                    initialPinchMidX = (event.getX(0) + event.getX(1)) / 2f;
                    initialPinchMidY = (event.getY(0) + event.getY(1)) / 2f;
                    gestureStartZoom = cropZoom;
                    gestureStartPanX = cropPanX;
                    gestureStartPanY = cropPanY;
                    if (activeCrop == null) {
                        activeCrop = crop != null ? crop : new CropDto(0.0, 0.0, 1.0, 1.0);
                    }
                    gestureStartViewCrop.set(computeCropViewRect(activeCrop));
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                if (touchMode == TouchMode.CROP_PINCH_ZOOM && event.getPointerCount() >= 2) {
                    float dist = Math.max(10f, pointerDistance(event));
                    float midX = (event.getX(0) + event.getX(1)) / 2f;
                    float midY = (event.getY(0) + event.getY(1)) / 2f;

                    float newZoom = Math.max(1f, Math.min(MAX_CROP_ZOOM, gestureStartZoom * (dist / initialPinchDist)));
                    cropZoom = newZoom;
                    cropPanX = gestureStartPanX + (midX - initialPinchMidX);
                    cropPanY = gestureStartPanY + (midY - initialPinchMidY);
                    computeImageRect();

                    // Ensure zoomed image covers the stationary crop frame (no empty gaps)
                    constrainPanToCoverRect(gestureStartViewCrop);
                    activeCrop = viewRectToCropDto(gestureStartViewCrop);
                    invalidate();
                    return true;
                }
                float dx = event.getX() - lastTouchX;
                float dy = event.getY() - lastTouchY;
                lastTouchX = event.getX();
                lastTouchY = event.getY();

                if (touchMode == TouchMode.CROP_HANDLE_DRAG) {
                    RectF cur = computeCropViewRect(activeCrop);
                    RectF bounds = new RectF(
                            Math.max(baseImageRect.left, displayedImageRect.left),
                            Math.max(baseImageRect.top, displayedImageRect.top),
                            Math.min(baseImageRect.right, displayedImageRect.right),
                            Math.min(baseImageRect.bottom, displayedImageRect.bottom));
                    applyCropHandleDelta(cur, activeCropHandle, dx, dy, bounds);
                    activeCrop = viewRectToCropDto(cur);
                    if (lockedCropAspect <= 0f) {
                        activeCropEnteredCustom = true;
                    }
                    invalidate();
                    return true;
                }
                if (touchMode == TouchMode.CROP_MOVE_OR_PAN) {
                    RectF cur = computeCropViewRect(activeCrop);
                    if (cropZoom > 1.01f) {
                        // Pan zoomed photo under the stationary crop box (Samsung Camera UX)
                        cropPanX += dx;
                        cropPanY += dy;
                        computeImageRect();
                        constrainPanToCoverRect(cur);
                        activeCrop = viewRectToCropDto(cur);
                    } else {
                        // Slide crop box inside image bounds
                        float shiftX = dx;
                        float shiftY = dy;
                        if (cur.left + shiftX < displayedImageRect.left) shiftX = displayedImageRect.left - cur.left;
                        if (cur.right + shiftX > displayedImageRect.right) shiftX = displayedImageRect.right - cur.right;
                        if (cur.top + shiftY < displayedImageRect.top) shiftY = displayedImageRect.top - cur.top;
                        if (cur.bottom + shiftY > displayedImageRect.bottom) shiftY = displayedImageRect.bottom - cur.bottom;
                        cur.offset(shiftX, shiftY);
                        activeCrop = viewRectToCropDto(cur);
                    }
                    invalidate();
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                if (touchMode == TouchMode.CROP_PINCH_ZOOM) {
                    int remainingIdx = event.getActionIndex() == 0 ? 1 : 0;
                    if (remainingIdx < event.getPointerCount()) {
                        lastTouchX = event.getX(remainingIdx);
                        lastTouchY = event.getY(remainingIdx);
                    }
                    touchMode = TouchMode.CROP_MOVE_OR_PAN;
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (touchMode != TouchMode.NONE) {
                    CropDto committed = activeCrop;
                    boolean custom = activeCropEnteredCustom;
                    touchMode = TouchMode.NONE;
                    activeCropHandle = CropHandle.NONE;
                    activeCrop = null;
                    activeCropEnteredCustom = false;
                    if (committed != null) {
                        // If essentially full frame (0,0,1,1) and zoom==1, treat as null unless Custom chosen
                        boolean isFull = committed.x < 0.005 && committed.y < 0.005
                                && committed.width > 0.99 && committed.height > 0.99;
                        this.crop = isFull ? null : committed;
                        if (listener != null) {
                            listener.onCropChanged(this.crop, custom && !isFull);
                        }
                    }
                    invalidate();
                    return true;
                }
                return false;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    private void constrainPanToCoverRect(@NonNull RectF viewCrop) {
        if (displayedImageRect.left > viewCrop.left) {
            cropPanX -= (displayedImageRect.left - viewCrop.left);
        } else if (displayedImageRect.right < viewCrop.right) {
            cropPanX += (viewCrop.right - displayedImageRect.right);
        }
        if (displayedImageRect.top > viewCrop.top) {
            cropPanY -= (displayedImageRect.top - viewCrop.top);
        } else if (displayedImageRect.bottom < viewCrop.bottom) {
            cropPanY += (viewCrop.bottom - displayedImageRect.bottom);
        }
        computeImageRect();
    }

    @NonNull
    private CropHandle hitTestCropHandle(float tx, float ty, @NonNull RectF r) {
        float cornerHit = 28f * density;
        if (Math.hypot(tx - r.left, ty - r.top) <= cornerHit) return CropHandle.TL;
        if (Math.hypot(tx - r.right, ty - r.top) <= cornerHit) return CropHandle.TR;
        if (Math.hypot(tx - r.left, ty - r.bottom) <= cornerHit) return CropHandle.BL;
        if (Math.hypot(tx - r.right, ty - r.bottom) <= cornerHit) return CropHandle.BR;

        float edgeHit = 22f * density;
        if (Math.abs(tx - r.left) <= edgeHit && ty >= r.top && ty <= r.bottom) return CropHandle.LEFT;
        if (Math.abs(tx - r.right) <= edgeHit && ty >= r.top && ty <= r.bottom) return CropHandle.RIGHT;
        if (Math.abs(ty - r.top) <= edgeHit && tx >= r.left && tx <= r.right) return CropHandle.TOP;
        if (Math.abs(ty - r.bottom) <= edgeHit && tx >= r.left && tx <= r.right) return CropHandle.BOTTOM;
        return CropHandle.NONE;
    }

    private void applyCropHandleDelta(
            @NonNull RectF r,
            @NonNull CropHandle handle,
            float dx,
            float dy,
            @NonNull RectF bounds) {
        float minW = Math.max(48f * density, bounds.width() * MIN_CROP_FRACTION);
        float minH = Math.max(48f * density, bounds.height() * MIN_CROP_FRACTION);

        float left = r.left;
        float top = r.top;
        float right = r.right;
        float bottom = r.bottom;

        switch (handle) {
            case TL:
                left = Math.max(bounds.left, Math.min(right - minW, left + dx));
                top = Math.max(bounds.top, Math.min(bottom - minH, top + dy));
                break;
            case TR:
                right = Math.min(bounds.right, Math.max(left + minW, right + dx));
                top = Math.max(bounds.top, Math.min(bottom - minH, top + dy));
                break;
            case BL:
                left = Math.max(bounds.left, Math.min(right - minW, left + dx));
                bottom = Math.min(bounds.bottom, Math.max(top + minH, bottom + dy));
                break;
            case BR:
                right = Math.min(bounds.right, Math.max(left + minW, right + dx));
                bottom = Math.min(bounds.bottom, Math.max(top + minH, bottom + dy));
                break;
            case LEFT:
                left = Math.max(bounds.left, Math.min(right - minW, left + dx));
                break;
            case RIGHT:
                right = Math.min(bounds.right, Math.max(left + minW, right + dx));
                break;
            case TOP:
                top = Math.max(bounds.top, Math.min(bottom - minH, top + dy));
                break;
            case BOTTOM:
                bottom = Math.min(bounds.bottom, Math.max(top + minH, bottom + dy));
                break;
            default:
                return;
        }

        if (lockedCropAspect > 0f) {
            float curW = right - left;
            float curH = bottom - top;
            boolean driveByWidth = (handle == CropHandle.LEFT || handle == CropHandle.RIGHT)
                    || (handle != CropHandle.TOP && handle != CropHandle.BOTTOM && Math.abs(dx) >= Math.abs(dy));
            if (driveByWidth) {
                float targetH = curW / lockedCropAspect;
                if (handle == CropHandle.TL || handle == CropHandle.TR) {
                    top = bottom - targetH;
                    if (top < bounds.top) {
                        top = bounds.top;
                        float clampedW = (bottom - top) * lockedCropAspect;
                        if (handle == CropHandle.TL) left = right - clampedW;
                        else right = left + clampedW;
                    }
                } else {
                    bottom = top + targetH;
                    if (bottom > bounds.bottom) {
                        bottom = bounds.bottom;
                        float clampedW = (bottom - top) * lockedCropAspect;
                        if (handle == CropHandle.BL || handle == CropHandle.LEFT) left = right - clampedW;
                        else right = left + clampedW;
                    }
                }
            } else {
                float targetW = curH * lockedCropAspect;
                if (handle == CropHandle.TL || handle == CropHandle.BL) {
                    left = right - targetW;
                    if (left < bounds.left) {
                        left = bounds.left;
                        float clampedH = (right - left) / lockedCropAspect;
                        if (handle == CropHandle.TL) top = bottom - clampedH;
                        else bottom = top + clampedH;
                    }
                } else {
                    right = left + targetW;
                    if (right > bounds.right) {
                        right = bounds.right;
                        float clampedH = (right - left) / lockedCropAspect;
                        if (handle == CropHandle.TR || handle == CropHandle.TOP) top = bottom - clampedH;
                        else bottom = top + clampedH;
                    }
                }
            }
            if ((right - left) < minW || (bottom - top) < minH) {
                return;
            }
        }

        r.set(left, top, right, bottom);
    }

    // ---- Sticker & Caption Layer Touch Handling (including Corner Handles) ----

    private boolean handleLayerTouchEvent(@NonNull MotionEvent event) {
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                float tx = event.getX();
                float ty = event.getY();

                // 1. First test on-canvas corner handles of the currently selected layer
                float[] center = new float[2];
                float[] delPt = new float[2];
                float[] zoomPt = new float[2];
                if (computeSelectedHandleWorldPoints(center, delPt, zoomPt)) {
                    float handleHitRadius = 26f * density;
                    if (Math.hypot(tx - delPt[0], ty - delPt[1]) <= handleHitRadius) {
                        boolean wasSticker = selectedIsSticker;
                        int removedIdx = selectedIndex;
                        selectedIndex = -1;
                        touchMode = TouchMode.NONE;
                        if (listener != null) {
                            listener.onLayerRemoved(wasSticker, removedIdx);
                        }
                        invalidate();
                        return true;
                    }
                    if (Math.hypot(tx - zoomPt[0], ty - zoomPt[1]) <= handleHitRadius) {
                        loadActiveTransformFromSelection();
                        handleCenterX = center[0];
                        handleCenterY = center[1];
                        handleStartDist = Math.max(12f, (float) Math.hypot(tx - handleCenterX, ty - handleCenterY));
                        handleStartAngle = (float) Math.toDegrees(Math.atan2(ty - handleCenterY, tx - handleCenterX));
                        gestureStartScale = activeScale;
                        gestureStartRotation = activeRotation;
                        touchMode = TouchMode.LAYER_HANDLE_ZOOM_ROTATE;
                        invalidate();
                        return true;
                    }
                }

                // 2. Otherwise test hit on captions / stickers
                if (hitTestAndSelect(tx, ty)) {
                    lastTouchX = tx;
                    lastTouchY = ty;
                    touchMode = TouchMode.LAYER_DRAG;
                    multiTouchGesture = false;
                    loadActiveTransformFromSelection();
                    invalidate();
                    return true;
                }

                // 3. Tapping empty area deselects current layer cleanly
                if (selectedIndex >= 0) {
                    selectedIndex = -1;
                    if (listener != null) {
                        listener.onLayerSelected(false, -1);
                    }
                    invalidate();
                }
                return false;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (touchMode == TouchMode.LAYER_DRAG && event.getPointerCount() >= 2) {
                    multiTouchGesture = true;
                    initialPinchDist = Math.max(10f, pointerDistance(event));
                    initialPinchAngle = pointerAngle(event);
                    gestureStartScale = activeScale;
                    gestureStartRotation = activeRotation;
                }
                return touchMode == TouchMode.LAYER_DRAG;
            }
            case MotionEvent.ACTION_MOVE: {
                if (touchMode == TouchMode.LAYER_HANDLE_ZOOM_ROTATE) {
                    float tx = event.getX();
                    float ty = event.getY();
                    float curDist = Math.max(12f, (float) Math.hypot(tx - handleCenterX, ty - handleCenterY));
                    float curAngle = (float) Math.toDegrees(Math.atan2(ty - handleCenterY, tx - handleCenterX));
                    activeScale = Math.max(0.2, Math.min(3.0, gestureStartScale * (curDist / handleStartDist)));
                    double deltaAngle = curAngle - handleStartAngle;
                    activeRotation = normalizeAngleDeg(gestureStartRotation + deltaAngle);
                    invalidate();
                    return true;
                }
                if (touchMode != TouchMode.LAYER_DRAG) return false;
                if (multiTouchGesture && event.getPointerCount() >= 2) {
                    float dist = Math.max(10f, pointerDistance(event));
                    float angle = pointerAngle(event);
                    activeScale = Math.max(0.2, Math.min(3.0, gestureStartScale * (dist / initialPinchDist)));
                    double deltaAngle = angle - initialPinchAngle;
                    activeRotation = normalizeAngleDeg(gestureStartRotation + deltaAngle);
                    invalidate();
                    return true;
                }
                float dx = event.getX() - lastTouchX;
                float dy = event.getY() - lastTouchY;
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                activeNx = Math.max(0.0, Math.min(1.0, activeNx + dx / displayedImageRect.width()));
                activeNy = Math.max(0.0, Math.min(1.0, activeNy + dy / displayedImageRect.height()));
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                multiTouchGesture = false;
                return touchMode == TouchMode.LAYER_DRAG;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (touchMode == TouchMode.LAYER_DRAG || touchMode == TouchMode.LAYER_HANDLE_ZOOM_ROTATE) {
                    touchMode = TouchMode.NONE;
                    multiTouchGesture = false;
                    commitActiveTransform();
                    invalidate();
                    return true;
                }
                return false;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    private static double normalizeAngleDeg(double deg) {
        double r = ((deg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
        return Math.max(-180.0, Math.min(180.0, r));
    }

    private boolean hitTestAndSelect(float tx, float ty) {
        // Test captions first (drawn on top)
        float[] halfWH = new float[2];
        for (int i = captions.size() - 1; i >= 0; i--) {
            CaptionLayerDto c = captions.get(i);
            float[] pos = normalizedToView((float) c.x, (float) c.y, displayedImageRect);
            computeCaptionHalfBounds(c, c.scale, halfWH);
            if (isPointInRotatedBox(tx, ty, pos[0], pos[1], halfWH[0] + 10f * density, halfWH[1] + 10f * density, c.rotationDegrees)) {
                selectedIsSticker = false;
                selectedIndex = i;
                if (listener != null) listener.onLayerSelected(false, i);
                return true;
            }
        }
        // Test stickers
        for (int i = stickers.size() - 1; i >= 0; i--) {
            StickerLayerDto s = stickers.get(i);
            float[] pos = normalizedToView((float) s.x, (float) s.y, displayedImageRect);
            float h = computeStickerHalfSize(s.scale) + 10f * density;
            if (isPointInRotatedBox(tx, ty, pos[0], pos[1], h, h, s.rotationDegrees)) {
                selectedIsSticker = true;
                selectedIndex = i;
                if (listener != null) listener.onLayerSelected(true, i);
                return true;
            }
        }
        return false;
    }

    private static boolean isPointInRotatedBox(
            float px, float py, float cx, float cy, float halfW, float halfH, double rotDeg) {
        double rad = Math.toRadians(-rotDeg);
        float dx = px - cx;
        float dy = py - cy;
        float lx = (float) (dx * Math.cos(rad) - dy * Math.sin(rad));
        float ly = (float) (dx * Math.sin(rad) + dy * Math.cos(rad));
        return Math.abs(lx) <= halfW && Math.abs(ly) <= halfH;
    }

    private void loadActiveTransformFromSelection() {
        if (selectedIsSticker && selectedIndex >= 0 && selectedIndex < stickers.size()) {
            StickerLayerDto s = stickers.get(selectedIndex);
            activeNx = s.x;
            activeNy = s.y;
            activeScale = s.scale;
            activeRotation = s.rotationDegrees;
        } else if (!selectedIsSticker && selectedIndex >= 0 && selectedIndex < captions.size()) {
            CaptionLayerDto c = captions.get(selectedIndex);
            activeNx = c.x;
            activeNy = c.y;
            activeScale = c.scale;
            activeRotation = c.rotationDegrees;
        }
    }

    private void commitActiveTransform() {
        if (listener == null || selectedIndex < 0) return;
        if (selectedIsSticker && selectedIndex < stickers.size()) {
            listener.onStickerTransformed(selectedIndex, activeNx, activeNy, activeScale, activeRotation);
        } else if (!selectedIsSticker && selectedIndex < captions.size()) {
            listener.onCaptionTransformed(selectedIndex, activeNx, activeNy, activeScale, activeRotation);
        }
    }

    private static float pointerDistance(@NonNull MotionEvent e) {
        float dx = e.getX(0) - e.getX(1);
        float dy = e.getY(0) - e.getY(1);
        return (float) Math.hypot(dx, dy);
    }

    private static float pointerAngle(@NonNull MotionEvent e) {
        return (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)));
    }

    @NonNull
    private static String shortStickerLabel(@NonNull String stickerId) {
        if (stickerId.startsWith("stk_stamp_")) return "HÀ NỘI";
        if ("stk_postmark_hanoi".equals(stickerId)) return "HÀ NỘI";
        if ("stk_date".equals(stickerId)) return "DATE";
        if ("stk_heart_red".equals(stickerId)) return "♥";
        return "HANOI";
    }
}
