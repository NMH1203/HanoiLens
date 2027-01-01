package vn.edu.usth.hanoilens.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Collection;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels;
import vn.edu.usth.hanoilens.ui.journal.PhotoEditorCanvasView;

/**
 * Client-side live Journey Stamp preview renderer for P39 Export (Task T56).
 *
 * <p>Mirrors backend {@code JourneyStampRenderer} geometry, palette, bundled typography,
 * postmark seal, and privacy redaction 1-to-1 across all 6 stamp styles so the preview matches
 * the authoritative server-rendered JPEG export.
 */
public final class JourneyStampRenderer {

    private static final String FONT_SERIF = "fnt_heritage_serif";
    private static final String FONT_SANS = "fnt_sans_clean";
    private static final String FONT_MONO = "fnt_postmark_mono";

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

    /** Backwards-compatible overload (JVM unit tests without Context). */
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
        return renderPreview(
                null, source, style, fields, locationPrecision,
                destinationName, districtName, dateDisplay, weatherDisplay);
    }

    /**
     * Renders a non-destructive preview bitmap matching backend {@code JourneyStampRenderer} across
     * all 6 stamp styles ({@code POSTCARD}, {@code FILM_BORDER}, {@code HERITAGE_MONOGRAM},
     * {@code MAP_STAMP}, {@code WEATHER}, {@code MINIMALIST}).
     */
    @NonNull
    public static Bitmap renderPreview(
            @Nullable Context context,
            @NonNull Bitmap source,
            @NonNull String style,
            @NonNull Collection<String> fields,
            @NonNull String locationPrecision,
            @Nullable String destinationName,
            @Nullable String districtName,
            @Nullable String dateDisplay,
            @Nullable String weatherDisplay) {
        String locationLine = formatPreviewLocation(locationPrecision, fields, destinationName, districtName);
        StringBuilder meta = new StringBuilder();
        if (fields.contains(PhotoEditModels.FIELD_CAPTURED_AT)
                && dateDisplay != null && !dateDisplay.trim().isEmpty()) {
            meta.append(dateDisplay.trim());
        }
        // Mirror backend T40 privacy rule: omit WEATHER label when locationPrecision == NONE
        if (!PhotoEditModels.PRECISION_NONE.equalsIgnoreCase(locationPrecision)
                && fields.contains(PhotoEditModels.FIELD_WEATHER)
                && weatherDisplay != null && !weatherDisplay.trim().isEmpty()) {
            if (meta.length() > 0) {
                meta.append(" · ");
            }
            meta.append(weatherDisplay.trim());
        }
        String metaLine = meta.toString();

        String normalized = style.trim().toUpperCase(java.util.Locale.ROOT);
        if (PhotoEditModels.STYLE_POSTCARD.equals(normalized) || "VINTAGE".equals(normalized)) {
            return renderPostcardFrame(context, source, locationLine, metaLine);
        }
        if (PhotoEditModels.STYLE_FILM_BORDER.equals(normalized)) {
            return renderFilmBorder(context, source, locationLine, metaLine);
        }
        if (PhotoEditModels.STYLE_HERITAGE_MONOGRAM.equals(normalized) || "HERITAGE".equals(normalized)) {
            return renderHeritageMonogram(context, source, locationLine, metaLine);
        }
        if (PhotoEditModels.STYLE_MAP_STAMP.equals(normalized)) {
            return renderMapStamp(context, source, locationLine, metaLine);
        }
        if (PhotoEditModels.STYLE_WEATHER.equals(normalized)) {
            return renderWeatherBanner(context, source, locationLine, metaLine);
        }
        return renderMinimalistOverlay(context, source, locationLine, metaLine);
    }

    private static Bitmap renderPostcardFrame(
            @Nullable Context context, Bitmap src, String locationLine, String metaLine) {
        int w = Math.max(1, src.getWidth());
        int h = Math.max(1, src.getHeight());
        int pad = Math.max(12, Math.round(Math.min(w, h) * 0.035f));
        int footerH = Math.max(54, Math.round(h * 0.14f));
        int outW = w + pad * 2;
        int outH = h + pad + footerH;

        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.rgb(250, 245, 236));
        drawSource(canvas, src, pad, pad, w, h);

        int footerTop = pad + h;
        Paint rulePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        rulePaint.setColor(Color.rgb(172, 42, 42));
        rulePaint.setStrokeWidth(Math.max(1.5f, pad * 0.12f));
        float ruleY = footerTop + Math.max(6, footerH / 10);
        canvas.drawLine(pad, ruleY, outW - pad, ruleY, rulePaint);

        drawStampTextBlock(
                context, canvas,
                pad + 4,
                footerTop + Math.max(12, footerH / 6),
                outW - pad * 2 - footerH,
                footerH - Math.max(14, footerH / 5),
                locationLine, metaLine,
                FONT_SERIF, FONT_SANS,
                Color.rgb(44, 34, 30),
                Color.rgb(110, 92, 82));

        drawPostmarkSeal(
                context, canvas,
                outW - pad - footerH / 2f,
                footerTop + footerH / 2f,
                Math.max(18f, footerH * 0.36f),
                Color.rgb(172, 42, 42));
        return out;
    }

    private static Bitmap renderFilmBorder(
            @Nullable Context context, Bitmap src, String locationLine, String metaLine) {
        int w = Math.max(1, src.getWidth());
        int h = Math.max(1, src.getHeight());
        int side = Math.max(12, Math.round(Math.min(w, h) * 0.04f));
        int footerH = Math.max(48, Math.round(h * 0.12f));
        int outW = w + side * 2;
        int outH = h + side + footerH;

        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.rgb(22, 20, 19));
        drawSource(canvas, src, side, side, w, h);

        drawStampTextBlock(
                context, canvas,
                side,
                side + h + Math.max(6, footerH / 8),
                w,
                footerH - Math.max(10, footerH / 6),
                locationLine, metaLine,
                FONT_MONO, FONT_MONO,
                Color.rgb(242, 184, 92),
                Color.rgb(210, 165, 100));
        return out;
    }

    private static Bitmap renderHeritageMonogram(
            @Nullable Context context, Bitmap src, String locationLine, String metaLine) {
        int w = Math.max(1, src.getWidth());
        int h = Math.max(1, src.getHeight());
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        drawSource(canvas, src, 0, 0, w, h);

        int inset = Math.max(8, Math.round(Math.min(w, h) * 0.025f));
        Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        framePaint.setStyle(Paint.Style.STROKE);
        framePaint.setColor(Color.argb(210, 218, 178, 92));
        framePaint.setStrokeWidth(Math.max(2f, inset * 0.25f));
        canvas.drawRect(inset, inset, w - inset, h - inset, framePaint);

        int barH = Math.max(46, Math.round(h * 0.14f));
        Paint gradPaint = new Paint();
        gradPaint.setShader(new LinearGradient(
                0, h - barH, 0, h,
                Color.argb(20, 25, 18, 14),
                Color.argb(205, 25, 18, 14),
                Shader.TileMode.CLAMP));
        canvas.drawRect(0, h - barH, w, h, gradPaint);

        drawStampTextBlock(
                context, canvas,
                inset * 2,
                h - barH + Math.max(6, barH / 8),
                w - inset * 4 - barH,
                barH - Math.max(10, barH / 6),
                locationLine, metaLine,
                FONT_SERIF, FONT_SANS,
                Color.rgb(255, 246, 228),
                Color.rgb(226, 206, 172));

        drawPostmarkSeal(
                context, canvas,
                w - inset * 2 - barH / 3f,
                h - barH / 2f,
                Math.max(16f, barH * 0.34f),
                Color.rgb(220, 178, 92));
        return out;
    }

    private static Bitmap renderMapStamp(
            @Nullable Context context, Bitmap src, String locationLine, String metaLine) {
        int w = Math.max(1, src.getWidth());
        int h = Math.max(1, src.getHeight());
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        drawSource(canvas, src, 0, 0, w, h);

        int margin = Math.max(10, Math.round(Math.min(w, h) * 0.03f));
        int cardH = Math.max(48, Math.round(h * 0.14f));
        int cardW = Math.max(120, w - margin * 2);
        int cardY = h - margin - cardH;
        float radius = Math.max(7f, cardH * 0.11f);
        int textInset = Math.max(12, Math.round(cardH * 0.22f));

        RectF rect = new RectF(margin, cardY, margin + cardW, cardY + cardH);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(Color.argb(224, 252, 248, 240));
        canvas.drawRoundRect(rect, radius, radius, bg);

        Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        border.setStyle(Paint.Style.STROKE);
        border.setColor(Color.argb(220, 165, 42, 42));
        border.setStrokeWidth(Math.max(2f, cardH * 0.028f));
        canvas.drawRoundRect(rect, radius, radius, border);

        drawStampTextBlock(
                context, canvas,
                margin + textInset,
                cardY + Math.max(6, cardH / 10),
                cardW - cardH - textInset - 8,
                cardH - Math.max(10, cardH / 6),
                locationLine, metaLine,
                FONT_MONO, FONT_SANS,
                Color.rgb(42, 32, 28),
                Color.rgb(115, 46, 42));

        drawPostmarkSeal(
                context, canvas,
                margin + cardW - cardH / 2f,
                cardY + cardH / 2f,
                Math.max(16f, cardH * 0.36f),
                Color.rgb(165, 42, 42));
        return out;
    }

    private static Bitmap renderWeatherBanner(
            @Nullable Context context, Bitmap src, String locationLine, String metaLine) {
        int w = Math.max(1, src.getWidth());
        int h = Math.max(1, src.getHeight());
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        drawSource(canvas, src, 0, 0, w, h);

        int barH = Math.max(46, Math.round(h * 0.13f));
        Paint gradPaint = new Paint();
        gradPaint.setShader(new LinearGradient(
                0, h - barH, 0, h,
                Color.argb(35, 18, 34, 52),
                Color.argb(210, 18, 34, 52),
                Shader.TileMode.CLAMP));
        canvas.drawRect(0, h - barH, w, h, gradPaint);

        int pad = Math.max(12, Math.round(w * 0.035f));
        drawStampTextBlock(
                context, canvas,
                pad,
                h - barH + Math.max(6, barH / 8),
                w - pad * 2,
                barH - Math.max(10, barH / 6),
                locationLine, metaLine,
                FONT_SANS, FONT_MONO,
                Color.rgb(248, 250, 255),
                Color.rgb(195, 220, 245));
        return out;
    }

    private static Bitmap renderMinimalistOverlay(
            @Nullable Context context, Bitmap src, String locationLine, String metaLine) {
        int w = Math.max(1, src.getWidth());
        int h = Math.max(1, src.getHeight());
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        drawSource(canvas, src, 0, 0, w, h);

        int barH = Math.max(42, Math.round(h * 0.12f));
        Paint gradPaint = new Paint();
        gradPaint.setShader(new LinearGradient(
                0, h - barH, 0, h,
                Color.argb(0, 0, 0, 0),
                Color.argb(185, 0, 0, 0),
                Shader.TileMode.CLAMP));
        canvas.drawRect(0, h - barH, w, h, gradPaint);

        int pad = Math.max(12, Math.round(w * 0.035f));
        drawStampTextBlock(
                context, canvas,
                pad,
                h - barH + Math.max(6, barH / 8),
                w - pad * 2,
                barH - Math.max(10, barH / 6),
                locationLine, metaLine,
                FONT_SANS, FONT_SANS,
                Color.WHITE,
                Color.rgb(220, 220, 220));
        return out;
    }

    private static void drawSource(Canvas canvas, Bitmap src, int left, int top, int w, int h) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(src, new Rect(0, 0, src.getWidth(), src.getHeight()),
                new Rect(left, top, left + w, top + h), p);
    }

    private static void drawStampTextBlock(
            @Nullable Context context,
            @NonNull Canvas canvas,
            int x,
            int y,
            int maxWidth,
            int boxHeight,
            @NonNull String locationLine,
            @NonNull String metaLine,
            @NonNull String primaryFontId,
            @NonNull String secondaryFontId,
            int primaryColor,
            int secondaryColor) {
        int safeWidth = Math.max(40, maxWidth);
        String primary = !locationLine.trim().isEmpty() ? locationLine.trim() : "HANOI LENS";
        String secondary = !metaLine.trim().isEmpty() ? metaLine.trim() : "";

        float primarySize = Math.max(12f, boxHeight * 0.34f);
        float secondarySize = Math.max(10f, boxHeight * 0.24f);

        Paint primaryPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        primaryPaint.setColor(primaryColor);
        primaryPaint.setTypeface(PhotoEditorCanvasView.resolveFontTypeface(context, primaryFontId));
        primaryPaint.setTextSize(primarySize);

        Paint.FontMetrics pfm = primaryPaint.getFontMetrics();
        float pAscent = -pfm.ascent;
        float pDescent = pfm.descent;
        String fittedPrimary = truncateToWidth(primary, primaryPaint, safeWidth);

        if (secondary.isEmpty()) {
            float baseline = y + (boxHeight + pAscent - pDescent) / 2f;
            canvas.drawText(fittedPrimary, x, baseline, primaryPaint);
        } else {
            float primaryBaseline = y + Math.max(pAscent, boxHeight * 0.44f);
            canvas.drawText(fittedPrimary, x, primaryBaseline, primaryPaint);

            Paint secondaryPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            secondaryPaint.setColor(secondaryColor);
            secondaryPaint.setTypeface(PhotoEditorCanvasView.resolveFontTypeface(context, secondaryFontId));
            secondaryPaint.setTextSize(secondarySize);
            Paint.FontMetrics sfm = secondaryPaint.getFontMetrics();
            float sAscent = -sfm.ascent;
            String fittedSecondary = truncateToWidth(secondary, secondaryPaint, safeWidth);
            float secondaryBaseline = primaryBaseline + Math.max(sAscent + 2f, boxHeight * 0.36f);
            canvas.drawText(fittedSecondary, x, Math.min(y + boxHeight, secondaryBaseline), secondaryPaint);
        }
    }

    private static void drawPostmarkSeal(
            @Nullable Context context,
            @NonNull Canvas canvas,
            float cx,
            float cy,
            float radius,
            int color) {
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setColor(color);
        ring.setStrokeWidth(Math.max(1.5f, radius * 0.09f));
        canvas.drawCircle(cx, cy, radius, ring);

        float inner = radius * 0.78f;
        ring.setStrokeWidth(Math.max(1f, radius * 0.04f));
        canvas.drawCircle(cx, cy, inner, ring);

        Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        labelPaint.setColor(color);
        labelPaint.setTypeface(PhotoEditorCanvasView.resolveFontTypeface(context, FONT_MONO));
        labelPaint.setTextSize(Math.max(7f, radius * 0.34f));
        labelPaint.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = labelPaint.getFontMetrics();
        float baseline = cy - (fm.ascent + fm.descent) / 2f;
        canvas.drawText("HN", cx, baseline, labelPaint);
    }

    @NonNull
    private static String truncateToWidth(@NonNull String text, @NonNull Paint paint, float maxWidth) {
        if (paint.measureText(text) <= maxWidth || text.length() <= 3) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text);
        while (sb.length() > 3 && paint.measureText(sb + "…") > maxWidth) {
            sb.setLength(sb.length() - 1);
        }
        return sb + "…";
    }
}
