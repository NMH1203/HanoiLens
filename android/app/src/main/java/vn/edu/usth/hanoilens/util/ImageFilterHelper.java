package vn.edu.usth.hanoilens.util;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Pure-Android {@link ColorMatrix} preview helper matching backend T48 nostalgic color presets
 * ({@code HANOI_FILM}, {@code SEPIA_1990}, {@code FADED_POSTCARD}) and manual tone sliders
 * ({@code exposure}, {@code highlights}, {@code shadows}, {@code temperature}) (Task T56).
 */
public final class ImageFilterHelper {

    public static final String PRESET_NONE = "";
    public static final String PRESET_HANOI_FILM = "HANOI_FILM";
    public static final String PRESET_SEPIA_1990 = "SEPIA_1990";
    public static final String PRESET_FADED_POSTCARD = "FADED_POSTCARD";

    private ImageFilterHelper() {
    }

    /**
     * Builds a combined {@link ColorMatrix} applying {@code presetId} first (mirroring server
     * order) followed by manual exposure, highlights, shadows, and temperature adjustments.
     */
    @NonNull
    public static ColorMatrix buildColorMatrix(
            @Nullable String presetId,
            float exposure,
            float highlights,
            float shadows,
            float temperature) {
        ColorMatrix result = new ColorMatrix();

        // 1. Color preset first (matches server PhotoEditRenderer order)
        if (PRESET_HANOI_FILM.equalsIgnoreCase(presetId)) {
            ColorMatrix sat = new ColorMatrix();
            sat.setSaturation(0.88f);
            ColorMatrix warm = new ColorMatrix(new float[]{
                    1.06f, 0f, 0f, 0f, 6f,
                    0f, 1.02f, 0f, 0f, 3f,
                    0f, 0f, 0.92f, 0f, 4f,
                    0f, 0f, 0f, 1f, 0f
            });
            result.postConcat(sat);
            result.postConcat(warm);
        } else if (PRESET_SEPIA_1990.equalsIgnoreCase(presetId)) {
            ColorMatrix sepia = new ColorMatrix(new float[]{
                    0.393f, 0.769f, 0.189f, 0f, 8f,
                    0.349f, 0.686f, 0.168f, 0f, 4f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
            });
            result.postConcat(sepia);
        } else if (PRESET_FADED_POSTCARD.equalsIgnoreCase(presetId)) {
            ColorMatrix sat = new ColorMatrix();
            sat.setSaturation(0.74f);
            ColorMatrix lift = new ColorMatrix(new float[]{
                    0.95f, 0f, 0f, 0f, 16f,
                    0f, 0.94f, 0f, 0f, 14f,
                    0f, 0f, 0.90f, 0f, 12f,
                    0f, 0f, 0f, 1f, 0f
            });
            result.postConcat(sat);
            result.postConcat(lift);
        }

        // 2. Manual exposure [-1..1] -> scale [0.5..1.5] + subtle lift
        float expScale = 1.0f + (clamp(exposure) * 0.45f);
        float expOffset = clamp(exposure) * 14f;

        // 3. Highlights & shadows approximated smoothly via contrast + shadow lift
        float contrast = 1.0f + (clamp(highlights) * 0.22f) - (clamp(shadows) * 0.12f);
        float liftOffset = (clamp(shadows) * 26f) + (clamp(highlights) * 8f);
        float scale = expScale * contrast;
        float translate = expOffset + liftOffset + (128f * (1f - contrast));

        // 4. Temperature [-1..1] -> warm amber (+) / cool blue (-)
        float temp = clamp(temperature);
        float rScale = scale * (1f + temp * 0.14f);
        float gScale = scale * (1f + temp * 0.03f);
        float bScale = scale * (1f - temp * 0.14f);

        ColorMatrix manual = new ColorMatrix(new float[]{
                rScale, 0f, 0f, 0f, translate + temp * 8f,
                0f, gScale, 0f, 0f, translate,
                0f, 0f, bScale, 0f, translate - temp * 8f,
                0f, 0f, 0f, 1f, 0f
        });
        result.postConcat(manual);
        return result;
    }

    @NonNull
    public static ColorMatrixColorFilter buildColorFilter(
            @Nullable String presetId,
            float exposure,
            float highlights,
            float shadows,
            float temperature) {
        return new ColorMatrixColorFilter(
                buildColorMatrix(presetId, exposure, highlights, shadows, temperature));
    }

    /** Renders a small square preview thumbnail for the P35 preset strip. */
    @NonNull
    public static Bitmap renderPresetThumbnail(@NonNull Bitmap source, @Nullable String presetId, int sizePx) {
        int safeSize = Math.max(48, sizePx);
        Bitmap out = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (presetId != null && !presetId.isEmpty()) {
            paint.setColorFilter(buildColorFilter(presetId, 0f, 0f, 0f, 0f));
        }
        int srcW = source.getWidth();
        int srcH = source.getHeight();
        int minSide = Math.min(srcW, srcH);
        int left = (srcW - minSide) / 2;
        int top = (srcH - minSide) / 2;
        android.graphics.Rect srcRect = new android.graphics.Rect(left, top, left + minSide, top + minSide);
        android.graphics.Rect dstRect = new android.graphics.Rect(0, 0, safeSize, safeSize);
        canvas.drawBitmap(source, srcRect, dstRect, paint);
        return out;
    }

    private static float clamp(float value) {
        return Math.max(-1f, Math.min(1f, value));
    }
}
