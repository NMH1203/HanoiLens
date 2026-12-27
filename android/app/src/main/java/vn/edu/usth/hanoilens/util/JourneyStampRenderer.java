package vn.edu.usth.hanoilens.util;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Collection;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels;

/**
 * Client-side live Journey Stamp preview renderer for P39 Export (Task T56).
 *
 * <p>Strictly mirrors server-side privacy redaction: when {@code locationPrecision} is
 * {@code NONE}, no destination name, district, city, weather city label, or coordinates are drawn.
 */
public final class JourneyStampRenderer {

    private JourneyStampRenderer() {
    }

    /** Formats the primary location headline according to {@code locationPrecision} and selected fields. */
    @NonNull
    public static String formatPreviewLocation(
            @NonNull String locationPrecision,
            @NonNull Collection<String> fields,
            @Nullable String destinationName,
            @Nullable String districtName) {
        if (PhotoEditModels.PRECISION_NONE.equalsIgnoreCase(locationPrecision)) {
            return "";
        }
        boolean wantDest = fields.contains(PhotoEditModels.FIELD_DESTINATION);
        boolean wantDistrict = fields.contains(PhotoEditModels.FIELD_DISTRICT);
        if (!wantDest && !wantDistrict) {
            return "";
        }
        String dest = destinationName == null ? "" : destinationName.trim();
        String district = districtName == null ? "" : districtName.trim();

        if (PhotoEditModels.PRECISION_DISTRICT.equalsIgnoreCase(locationPrecision)) {
            return district.isEmpty() ? "Hà Nội" : district + ", Hà Nội";
        }
        if (wantDest && !dest.isEmpty()) {
            if (wantDistrict && !district.isEmpty() && !dest.contains(district)) {
                return dest + ", " + district;
            }
            return dest;
        }
        return district.isEmpty() ? "" : district + ", Hà Nội";
    }

    /**
     * Renders a non-destructive preview bitmap with the selected Journey Stamp overlay.
     * The actual authoritative export JPEG is always generated on the backend via
     * {@code POST /v1/photos/{photoId}/exports}.
     */
    @NonNull
    public static Bitmap renderPreview(
            @NonNull Bitmap source,
            @NonNull String style,
            @NonNull Collection<String> fields,
            @NonNull String locationPrecision,
            @Nullable String destinationName,
            @Nullable String districtName,
            @Nullable String dateDisplay,
            @Nullable String weatherDisplay) {
        int srcW = Math.max(1, source.getWidth());
        int srcH = Math.max(1, source.getHeight());

        boolean framed = PhotoEditModels.STYLE_POSTCARD.equalsIgnoreCase(style)
                || PhotoEditModels.STYLE_FILM_BORDER.equalsIgnoreCase(style);

        int pad = framed ? Math.max(18, Math.round(srcW * 0.04f)) : 0;
        int footerH = framed ? Math.max(76, Math.round(srcH * 0.16f)) : 0;
        int outW = srcW + pad * 2;
        int outH = srcH + pad + footerH + (framed ? pad : 0);

        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);

        if (PhotoEditModels.STYLE_FILM_BORDER.equalsIgnoreCase(style)) {
            canvas.drawColor(Color.parseColor("#1D1916"));
        } else if (PhotoEditModels.STYLE_POSTCARD.equalsIgnoreCase(style)) {
            canvas.drawColor(Color.parseColor("#FFF8F1"));
        }

        Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(source, new Rect(0, 0, srcW, srcH), new Rect(pad, pad, pad + srcW, pad + srcH), bitmapPaint);

        String primaryLine = formatPreviewLocation(locationPrecision, fields, destinationName, districtName);
        StringBuilder meta = new StringBuilder();
        if (fields.contains(PhotoEditModels.FIELD_CAPTURED_AT) && dateDisplay != null && !dateDisplay.trim().isEmpty()) {
            meta.append(dateDisplay.trim());
        }
        // Mirror backend T40 privacy rule: omit WEATHER label when locationPrecision == NONE
        if (!PhotoEditModels.PRECISION_NONE.equalsIgnoreCase(locationPrecision)
                && fields.contains(PhotoEditModels.FIELD_WEATHER)
                && weatherDisplay != null
                && !weatherDisplay.trim().isEmpty()) {
            if (meta.length() > 0) {
                meta.append(" · ");
            }
            meta.append(weatherDisplay.trim());
        }
        String secondaryLine = meta.toString();

        if (PhotoEditModels.STYLE_FILM_BORDER.equalsIgnoreCase(style)) {
            drawFilmFooter(canvas, outW, outH, pad, footerH, primaryLine, secondaryLine);
        } else if (PhotoEditModels.STYLE_POSTCARD.equalsIgnoreCase(style)) {
            drawPostcardOverlayPill(canvas, pad, pad + srcH, srcW, primaryLine, secondaryLine, true);
        } else {
            drawTranslucentStampCard(canvas, srcW, srcH, style, primaryLine, secondaryLine);
        }
        return out;
    }

    private static void drawFilmFooter(
            @NonNull Canvas canvas,
            int outW,
            int outH,
            int pad,
            int footerH,
            @NonNull String primary,
            @NonNull String secondary) {
        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        titlePaint.setColor(Color.parseColor("#F5DFC6"));
        titlePaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        titlePaint.setTextSize(Math.max(22f, outW * 0.036f));

        Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        subPaint.setColor(Color.parseColor("#C7B49E"));
        subPaint.setTypeface(Typeface.MONOSPACE);
        subPaint.setTextSize(Math.max(16f, outW * 0.025f));

        float baseY = outH - pad - footerH * 0.45f;
        String headline = primary.isEmpty() ? "HANOI LENS · 35MM" : primary;
        canvas.drawText(headline, pad + 12f, baseY, titlePaint);
        if (!secondary.isEmpty()) {
            canvas.drawText(secondary, pad + 12f, baseY + subPaint.getTextSize() * 1.35f, subPaint);
        }
    }

    private static void drawPostcardOverlayPill(
            @NonNull Canvas canvas,
            int left,
            int photoBottom,
            int photoW,
            @NonNull String primary,
            @NonNull String secondary,
            boolean warmCard) {
        drawStampCard(canvas, left + photoW * 0.04f, photoBottom - Math.max(92f, photoW * 0.16f),
                photoW * 0.78f, Math.max(78f, photoW * 0.135f), primary, secondary,
                warmCard ? Color.argb(238, 255, 248, 241) : Color.argb(228, 255, 252, 248),
                Color.parseColor("#1F1B17"), Color.parseColor("#51453A"));
    }

    private static void drawTranslucentStampCard(
            @NonNull Canvas canvas,
            int w,
            int h,
            @NonNull String style,
            @NonNull String primary,
            @NonNull String secondary) {
        float cardW = w * 0.78f;
        float cardH = Math.max(82f, w * 0.14f);
        float x = w * 0.045f;
        float y = h - cardH - h * 0.04f;

        int bgColor;
        int fgPrimary;
        int fgSecondary;
        if (PhotoEditModels.STYLE_MINIMALIST.equalsIgnoreCase(style)) {
            bgColor = Color.argb(175, 24, 20, 17);
            fgPrimary = Color.WHITE;
            fgSecondary = Color.parseColor("#E3D8CC");
        } else if (PhotoEditModels.STYLE_HERITAGE_MONOGRAM.equalsIgnoreCase(style)) {
            bgColor = Color.argb(235, 251, 242, 234);
            fgPrimary = Color.parseColor("#7A2E3A");
            fgSecondary = Color.parseColor("#51453A");
        } else if (PhotoEditModels.STYLE_WEATHER.equalsIgnoreCase(style)) {
            bgColor = Color.argb(228, 235, 247, 244);
            fgPrimary = Color.parseColor("#0F3D33");
            fgSecondary = Color.parseColor("#2D6A5C");
        } else {
            bgColor = Color.argb(236, 255, 248, 241);
            fgPrimary = Color.parseColor("#1F1B17");
            fgSecondary = Color.parseColor("#51453A");
        }
        drawStampCard(canvas, x, y, cardW, cardH, primary, secondary, bgColor, fgPrimary, fgSecondary);
    }

    private static void drawStampCard(
            @NonNull Canvas canvas,
            float x,
            float y,
            float cardW,
            float cardH,
            @NonNull String primary,
            @NonNull String secondary,
            int bgColor,
            int fgPrimary,
            int fgSecondary) {
        RectF rect = new RectF(x, y, x + cardW, y + cardH);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(bgColor);
        float radius = cardH * 0.22f;
        canvas.drawRoundRect(rect, radius, radius, bg);

        // Circular heritage seal badge on left of stamp card (matches P39 mockup)
        float sealRadius = cardH * 0.30f;
        float sealCx = x + cardH * 0.50f;
        float sealCy = y + cardH * 0.50f;
        Paint sealRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        sealRing.setStyle(Paint.Style.STROKE);
        sealRing.setStrokeWidth(Math.max(2f, cardH * 0.028f));
        sealRing.setColor(Color.parseColor("#A63A2A"));
        canvas.drawCircle(sealCx, sealCy, sealRadius, sealRing);

        Paint sealText = new Paint(Paint.ANTI_ALIAS_FLAG);
        sealText.setColor(Color.parseColor("#A63A2A"));
        sealText.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
        sealText.setTextSize(sealRadius * 0.85f);
        sealText.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("HL", sealCx, sealCy + sealText.getTextSize() * 0.34f, sealText);

        float textX = x + cardH * 0.94f;
        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        titlePaint.setColor(fgPrimary);
        titlePaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        titlePaint.setTextSize(Math.max(18f, cardH * 0.27f));

        Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        subPaint.setColor(fgSecondary);
        subPaint.setTextSize(Math.max(14f, cardH * 0.21f));

        String headline = primary.isEmpty() ? "Hanoi Lens" : primary;
        if (secondary.isEmpty()) {
            canvas.drawText(headline, textX, y + cardH * 0.58f, titlePaint);
        } else {
            canvas.drawText(headline, textX, y + cardH * 0.44f, titlePaint);
            canvas.drawText(secondary, textX, y + cardH * 0.76f, subPaint);
        }
    }
}
