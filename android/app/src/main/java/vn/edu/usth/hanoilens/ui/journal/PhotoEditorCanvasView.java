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
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.CaptionLayerDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.CropDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.StickerLayerDto;
import vn.edu.usth.hanoilens.util.ImageFilterHelper;

/**
 * Interactive non-destructive editor canvas for P35 (Task T56).
 *
 * <p>Displays the downsampled photo with live {@link ImageFilterHelper} color matrix, rotation,
 * normalized crop overlay, and draggable/scalable/rotatable sticker &amp; caption layers. All
 * coordinates are normalized strictly relative to the fitted image rectangle ({@code [0..1]}) so
 * client previews align accurately with backend {@code PhotoEditRenderer}.
 */
public class PhotoEditorCanvasView extends View {

    public interface OnLayerTransformListener {
        void onLayerSelected(boolean isSticker, int index);

        void onStickerTransformed(int index, double nx, double ny, double scale, double rotationDeg);

        void onCaptionTransformed(int index, double nx, double ny, double scale, double rotationDeg);
    }

    private Bitmap sourceBitmap;
    private String colorPreset = "";
    private float exposure = 0f;
    private float highlights = 0f;
    private float shadows = 0f;
    private float temperature = 0f;
    private float rotationDegrees = 0f;
    @Nullable
    private CropDto crop;

    private final List<StickerLayerDto> stickers = new ArrayList<>();
    private final List<CaptionLayerDto> captions = new ArrayList<>();
    private final Map<String, Bitmap> stickerBitmaps = new HashMap<>();

    private boolean selectedIsSticker = false;
    private int selectedIndex = -1;

    private final RectF displayedImageRect = new RectF();
    private final Matrix drawMatrix = new Matrix();
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint scrimPaint = new Paint();
    private final Paint cropBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectionBoxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint captionTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint captionShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stampFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stampStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private OnLayerTransformListener listener;

    // Touch gesture tracking
    private float lastTouchX;
    private float lastTouchY;
    private float initialPinchDist;
    private float initialPinchAngle;
    private double gestureStartScale = 1.0;
    private double gestureStartRotation = 0.0;
    private double activeNx;
    private double activeNy;
    private double activeScale = 1.0;
    private double activeRotation = 0.0;
    private boolean draggingLayer = false;
    private boolean multiTouchGesture = false;

    public PhotoEditorCanvasView(@NonNull Context context) {
        this(context, null);
    }

    public PhotoEditorCanvasView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public PhotoEditorCanvasView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        scrimPaint.setColor(Color.argb(145, 20, 16, 14));

        cropBorderPaint.setStyle(Paint.Style.STROKE);
        cropBorderPaint.setColor(Color.WHITE);
        cropBorderPaint.setStrokeWidth(4f);

        selectionBoxPaint.setStyle(Paint.Style.STROKE);
        selectionBoxPaint.setColor(Color.WHITE);
        selectionBoxPaint.setStrokeWidth(3f);
        selectionBoxPaint.setPathEffect(new DashPathEffect(new float[]{14f, 10f}, 0f));

        captionTextPaint.setTextAlign(Paint.Align.CENTER);
        captionShadowPaint.setTextAlign(Paint.Align.CENTER);
        captionShadowPaint.setColor(Color.argb(130, 0, 0, 0));

        stampFillPaint.setColor(Color.parseColor("#FFF8E7"));
        stampStrokePaint.setStyle(Paint.Style.STROKE);
        stampStrokePaint.setColor(Color.parseColor("#A63A2A"));
        stampStrokePaint.setStrokeWidth(4f);
        stampStrokePaint.setPathEffect(new DashPathEffect(new float[]{8f, 6f}, 0f));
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

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        computeImageRect();
    }

    private void computeImageRect() {
        displayedImageRect.setEmpty();
        if (sourceBitmap == null || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        float vw = getWidth();
        float vh = getHeight();
        boolean swapped = Math.abs(Math.round(rotationDegrees) % 180) == 90;
        float bw = swapped ? sourceBitmap.getHeight() : sourceBitmap.getWidth();
        float bh = swapped ? sourceBitmap.getWidth() : sourceBitmap.getHeight();
        if (bw <= 0 || bh <= 0) {
            return;
        }
        float scale = Math.min(vw / bw, vh / bh);
        float drawW = bw * scale;
        float drawH = bh * scale;
        float left = (vw - drawW) / 2f;
        float top = (vh - drawH) / 2f;
        displayedImageRect.set(left, top, left + drawW, top + drawH);

        drawMatrix.reset();
        drawMatrix.postTranslate(-sourceBitmap.getWidth() / 2f, -sourceBitmap.getHeight() / 2f);
        drawMatrix.postRotate(rotationDegrees);
        drawMatrix.postScale(scale, scale);
        drawMatrix.postTranslate(displayedImageRect.centerX(), displayedImageRect.centerY());
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (sourceBitmap == null || displayedImageRect.isEmpty()) {
            return;
        }
        canvas.drawBitmap(sourceBitmap, drawMatrix, bitmapPaint);

        if (crop != null) {
            drawCropOverlay(canvas);
        }

        // Draw stickers
        for (int i = 0; i < stickers.size(); i++) {
            StickerLayerDto s = stickers.get(i);
            boolean isActive = draggingLayer && selectedIsSticker && selectedIndex == i;
            double nx = isActive ? activeNx : s.x;
            double ny = isActive ? activeNy : s.y;
            double sc = isActive ? activeScale : s.scale;
            double rot = isActive ? activeRotation : s.rotationDegrees;
            drawStickerLayer(canvas, s, nx, ny, sc, rot, selectedIsSticker && selectedIndex == i);
        }

        // Draw captions
        for (int i = 0; i < captions.size(); i++) {
            CaptionLayerDto c = captions.get(i);
            boolean isActive = draggingLayer && !selectedIsSticker && selectedIndex == i;
            double nx = isActive ? activeNx : c.x;
            double ny = isActive ? activeNy : c.y;
            double sc = isActive ? activeScale : c.scale;
            double rot = isActive ? activeRotation : c.rotationDegrees;
            drawCaptionLayer(canvas, c, nx, ny, sc, rot, !selectedIsSticker && selectedIndex == i);
        }
    }

    private void drawCropOverlay(@NonNull Canvas canvas) {
        if (crop == null) return;
        float cx = displayedImageRect.left + (float) crop.x * displayedImageRect.width();
        float cy = displayedImageRect.top + (float) crop.y * displayedImageRect.height();
        float cw = (float) crop.width * displayedImageRect.width();
        float ch = (float) crop.height * displayedImageRect.height();
        RectF cropRect = new RectF(cx, cy, cx + cw, cy + ch);

        // Dim 4 outside regions around crop frame
        canvas.drawRect(displayedImageRect.left, displayedImageRect.top, displayedImageRect.right, cropRect.top, scrimPaint);
        canvas.drawRect(displayedImageRect.left, cropRect.bottom, displayedImageRect.right, displayedImageRect.bottom, scrimPaint);
        canvas.drawRect(displayedImageRect.left, cropRect.top, cropRect.left, cropRect.bottom, scrimPaint);
        canvas.drawRect(cropRect.right, cropRect.top, displayedImageRect.right, cropRect.bottom, scrimPaint);
        canvas.drawRect(cropRect, cropBorderPaint);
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
        float baseSize = Math.min(displayedImageRect.width(), displayedImageRect.height()) * 0.24f;
        float half = (float) (baseSize * scale / 2.0);

        canvas.save();
        canvas.translate(pos[0], pos[1]);
        canvas.rotate((float) rotDeg);

        RectF box = new RectF(-half, -half, half, half);
        Bitmap bmp = stickerBitmaps.get(sticker.stickerId);
        if (bmp != null) {
            canvas.drawBitmap(bmp, null, box, null);
            if (sticker.text != null && !sticker.text.trim().isEmpty()) {
                Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                badgePaint.setColor(Color.argb(215, 250, 245, 234));
                Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                textPaint.setColor(Color.parseColor("#6B2418"));
                textPaint.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
                textPaint.setTextAlign(Paint.Align.CENTER);
                textPaint.setTextSize(Math.max(16f, half * 0.28f));
                String custom = sticker.text.trim();
                float textW = textPaint.measureText(custom);
                float padX = 12f;
                float bandH = textPaint.getTextSize() * 1.45f;
                RectF pill = new RectF(
                        -Math.min(half, textW / 2f + padX),
                        half - bandH,
                        Math.min(half, textW / 2f + padX),
                        half);
                canvas.drawRoundRect(pill, 8f, 8f, badgePaint);
                canvas.drawText(custom, 0f, pill.bottom - textPaint.getTextSize() * 0.3f, textPaint);
            }
        } else {
            // Heritage postage-stamp style fallback matching P35 mockup
            canvas.drawRoundRect(box, 10f, 10f, stampFillPaint);
            canvas.drawRoundRect(box, 10f, 10f, stampStrokePaint);
            Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            labelPaint.setColor(Color.parseColor("#A63A2A"));
            labelPaint.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
            labelPaint.setTextAlign(Paint.Align.CENTER);
            labelPaint.setTextSize(Math.max(18f, half * 0.32f));
            String label = sticker.text != null ? sticker.text : shortStickerLabel(sticker.stickerId);
            canvas.drawText(label, 0f, labelPaint.getTextSize() * 0.35f, labelPaint);
        }

        if (selected) {
            RectF sel = new RectF(box.left - 8f, box.top - 8f, box.right + 8f, box.bottom + 8f);
            canvas.drawRect(sel, selectionBoxPaint);
        }
        canvas.restore();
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
        Typeface tf = resolveFontTypeface(caption.fontId);
        captionTextPaint.setTypeface(tf);
        captionTextPaint.setTextSize(textSize);
        try {
            captionTextPaint.setColor(Color.parseColor(caption.color));
        } catch (IllegalArgumentException ignored) {
            captionTextPaint.setColor(Color.parseColor("#FFF8F1"));
        }
        captionShadowPaint.setTypeface(tf);
        captionShadowPaint.setTextSize(textSize);

        float textWidth = captionTextPaint.measureText(caption.text);
        float halfW = textWidth / 2f + 22f;
        float halfH = textSize * 0.72f;

        canvas.save();
        canvas.translate(pos[0], pos[1]);
        canvas.rotate((float) rotDeg);
        float baseline = textSize * 0.34f;
        canvas.drawText(caption.text, 2f, baseline + 2f, captionShadowPaint);
        canvas.drawText(caption.text, 0f, baseline, captionTextPaint);

        if (selected) {
            canvas.drawRect(new RectF(-halfW, -halfH, halfW, halfH), selectionBoxPaint);
        }
        canvas.restore();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(@NonNull MotionEvent event) {
        if (displayedImageRect.isEmpty()) {
            return false;
        }
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                if (hitTestAndSelect(event.getX(), event.getY())) {
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                    draggingLayer = true;
                    multiTouchGesture = false;
                    loadActiveTransformFromSelection();
                    invalidate();
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (draggingLayer && event.getPointerCount() >= 2) {
                    multiTouchGesture = true;
                    initialPinchDist = Math.max(10f, pointerDistance(event));
                    initialPinchAngle = pointerAngle(event);
                    gestureStartScale = activeScale;
                    gestureStartRotation = activeRotation;
                }
                return draggingLayer;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!draggingLayer) return false;
                if (multiTouchGesture && event.getPointerCount() >= 2) {
                    float dist = Math.max(10f, pointerDistance(event));
                    float angle = pointerAngle(event);
                    activeScale = Math.max(0.2, Math.min(3.0, gestureStartScale * (dist / initialPinchDist)));
                    double deltaAngle = angle - initialPinchAngle;
                    activeRotation = Math.max(-180.0, Math.min(180.0, gestureStartRotation + deltaAngle));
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
                return draggingLayer;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (draggingLayer) {
                    draggingLayer = false;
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

    private boolean hitTestAndSelect(float tx, float ty) {
        // Test captions first (drawn on top)
        for (int i = captions.size() - 1; i >= 0; i--) {
            CaptionLayerDto c = captions.get(i);
            float[] pos = normalizedToView((float) c.x, (float) c.y, displayedImageRect);
            if (Math.hypot(tx - pos[0], ty - pos[1]) < 150f * c.scale) {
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
            if (Math.hypot(tx - pos[0], ty - pos[1]) < 130f * s.scale) {
                selectedIsSticker = true;
                selectedIndex = i;
                if (listener != null) listener.onLayerSelected(true, i);
                return true;
            }
        }
        return false;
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
    private static Typeface resolveFontTypeface(@Nullable String fontId) {
        if ("fnt_postmark_mono".equals(fontId)) {
            return Typeface.MONOSPACE;
        }
        if ("fnt_heritage_serif".equals(fontId) || "fnt_handwriting_brush".equals(fontId)) {
            return Typeface.create(Typeface.SERIF, Typeface.ITALIC);
        }
        if ("fnt_handwriting_pen".equals(fontId)) {
            return Typeface.create(Typeface.SERIF, Typeface.NORMAL);
        }
        return Typeface.SANS_SERIF;
    }

    @NonNull
    private static String shortStickerLabel(@NonNull String stickerId) {
        if (stickerId.contains("date")) return "HÀ NỘI";
        if (stickerId.contains("heart")) return "♥ HN";
        if (stickerId.contains("stamp")) return "TEM";
        if (stickerId.contains("badge")) return "★ HL";
        return "HANOI";
    }
}
