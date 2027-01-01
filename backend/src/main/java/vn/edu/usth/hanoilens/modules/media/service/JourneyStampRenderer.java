package vn.edu.usth.hanoilens.modules.media.service;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/**
 * Renders Hanoi Lens Journey Stamp watermarks onto validated, orientation-normalized images and
 * re-encodes as clean {@code TYPE_INT_RGB} JPEG with 100% GPS and device EXIF stripped (Task T40,
 * SECURITY.md §6).
 *
 * <p>Privacy rule: only prints {@code locationDisplay} already computed by
 * {@link PhotoLocationPolicy}. When {@code locationDisplay} is blank (e.g. {@code NONE} precision),
 * zero location text or coordinates are drawn.
 */
@Service
public class JourneyStampRenderer {

    public static final String OUTPUT_CONTENT_TYPE = ImageValidationService.CONTENT_TYPE_JPEG;

    private static final Logger log = LoggerFactory.getLogger(JourneyStampRenderer.class);
    private static final ZoneId HANOI_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter CAPTURE_FORMATTER =
            DateTimeFormatter.ofPattern("dd · MM · yyyy  HH:mm", Locale.ROOT).withZone(HANOI_ZONE);

    private static final String FONT_SERIF = "media/fonts/DroidSerif-Bold.ttf";
    private static final String FONT_SANS = "media/fonts/DroidSans.ttf";
    private static final String FONT_MONO = "media/fonts/JetBrainsMono-Regular.ttf";

    public record RenderSpec(
            String stampStyle,
            List<String> fields,
            String locationDisplay,
            Instant capturedAt,
            String weatherText,
            int quality
    ) {
    }

    private final ImageValidationService validationService;
    private final ImageProcessingService imageProcessingService;
    private final Map<String, Font> fontCache = new ConcurrentHashMap<>();

    public JourneyStampRenderer(
            ImageValidationService validationService,
            ImageProcessingService imageProcessingService) {
        this.validationService = validationService;
        this.imageProcessingService = imageProcessingService;
    }

    public byte[] render(byte[] sourceBytes, RenderSpec spec) {
        ValidatedImage validated = validationService.validateAndDecode(sourceBytes, null);
        int orientation = imageProcessingService.readExifOrientation(sourceBytes);
        BufferedImage upright = toOpaqueRgb(
                imageProcessingService.normalizeOrientation(validated.image(), orientation));

        String style = spec != null && spec.stampStyle() != null
                ? spec.stampStyle().trim().toUpperCase(Locale.ROOT)
                : "POSTCARD";
        List<String> fields = spec != null && spec.fields() != null ? spec.fields() : List.of();
        String locationLine = spec != null && spec.locationDisplay() != null ? spec.locationDisplay().trim() : "";
        String metaLine = buildMetaLine(fields, spec != null ? spec.capturedAt() : null,
                spec != null ? spec.weatherText() : null);

        BufferedImage stamped = switch (style) {
            case "POSTCARD", "VINTAGE" -> renderPostcardFrame(upright, locationLine, metaLine);
            case "FILM_BORDER" -> renderFilmBorder(upright, locationLine, metaLine);
            case "HERITAGE_MONOGRAM", "HERITAGE" -> renderHeritageMonogram(upright, locationLine, metaLine);
            case "MAP_STAMP" -> renderMapStamp(upright, locationLine, metaLine);
            case "WEATHER" -> renderWeatherBanner(upright, locationLine, metaLine);
            default -> renderMinimalistOverlay(upright, locationLine, metaLine);
        };

        int q = spec != null ? Math.max(1, Math.min(100, spec.quality())) : 90;
        return imageProcessingService.encodeCleanJpeg(stamped, q / 100.0f);
    }

    private BufferedImage renderPostcardFrame(BufferedImage src, String locationLine, String metaLine) {
        int w = src.getWidth();
        int h = src.getHeight();
        int pad = Math.max(12, Math.round(Math.min(w, h) * 0.035f));
        int footerH = Math.max(54, Math.round(h * 0.14f));
        int outW = w + pad * 2;
        int outH = h + pad + footerH;

        BufferedImage out = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            applyQualityHints(g);
            g.setColor(new Color(250, 245, 236));
            g.fillRect(0, 0, outW, outH);
            g.drawImage(src, pad, pad, null);

            // Heritage crimson divider rule
            int footerTop = pad + h;
            g.setColor(new Color(172, 42, 42));
            g.setStroke(new BasicStroke(Math.max(1.5f, pad * 0.12f)));
            g.drawLine(pad, footerTop + Math.max(6, footerH / 10), outW - pad, footerTop + Math.max(6, footerH / 10));

            drawStampTextBlock(
                    g,
                    pad + 4,
                    footerTop + Math.max(12, footerH / 6),
                    outW - pad * 2 - footerH,
                    footerH - Math.max(14, footerH / 5),
                    locationLine,
                    metaLine,
                    FONT_SERIF,
                    FONT_SANS,
                    new Color(44, 34, 30),
                    new Color(110, 92, 82));

            drawPostmarkSeal(g, outW - pad - footerH / 2, footerTop + footerH / 2,
                    Math.max(18, (int) (footerH * 0.36)), new Color(172, 42, 42));
        } finally {
            g.dispose();
        }
        return out;
    }

    private BufferedImage renderFilmBorder(BufferedImage src, String locationLine, String metaLine) {
        int w = src.getWidth();
        int h = src.getHeight();
        int side = Math.max(12, Math.round(Math.min(w, h) * 0.04f));
        int footerH = Math.max(48, Math.round(h * 0.12f));
        int outW = w + side * 2;
        int outH = h + side + footerH;

        BufferedImage out = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            applyQualityHints(g);
            g.setColor(new Color(22, 20, 19));
            g.fillRect(0, 0, outW, outH);
            g.drawImage(src, side, side, null);

            drawStampTextBlock(
                    g,
                    side,
                    side + h + Math.max(6, footerH / 8),
                    w,
                    footerH - Math.max(10, footerH / 6),
                    locationLine,
                    metaLine,
                    FONT_MONO,
                    FONT_MONO,
                    new Color(242, 184, 92),
                    new Color(210, 165, 100));
        } finally {
            g.dispose();
        }
        return out;
    }

    private BufferedImage renderHeritageMonogram(BufferedImage src, String locationLine, String metaLine) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = copyRgb(src);
        Graphics2D g = out.createGraphics();
        try {
            applyQualityHints(g);
            int inset = Math.max(8, Math.round(Math.min(w, h) * 0.025f));
            g.setColor(new Color(218, 178, 92, 210));
            g.setStroke(new BasicStroke(Math.max(2f, inset * 0.25f)));
            g.drawRect(inset, inset, w - inset * 2, h - inset * 2);

            int barH = Math.max(46, Math.round(h * 0.14f));
            g.setPaint(new GradientPaint(0, h - barH, new Color(25, 18, 14, 20), 0, h, new Color(25, 18, 14, 205)));
            g.fillRect(0, h - barH, w, barH);

            drawStampTextBlock(
                    g,
                    inset * 2,
                    h - barH + Math.max(6, barH / 8),
                    w - inset * 4 - barH,
                    barH - Math.max(10, barH / 6),
                    locationLine,
                    metaLine,
                    FONT_SERIF,
                    FONT_SANS,
                    new Color(255, 246, 228),
                    new Color(226, 206, 172));

            drawPostmarkSeal(g, w - inset * 2 - barH / 3, h - barH / 2,
                    Math.max(16, (int) (barH * 0.34)), new Color(220, 178, 92));
        } finally {
            g.dispose();
        }
        return out;
    }

    private BufferedImage renderMapStamp(BufferedImage src, String locationLine, String metaLine) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = copyRgb(src);
        Graphics2D g = out.createGraphics();
        try {
            applyQualityHints(g);
            int margin = Math.max(10, Math.round(Math.min(w, h) * 0.03f));
            int cardH = Math.max(48, Math.round(h * 0.14f));
            int cardW = Math.max(120, w - margin * 2);
            int cardY = h - margin - cardH;
            int arc = Math.max(14, Math.round(cardH * 0.22f));
            int textInset = Math.max(12, Math.round(cardH * 0.22f));

            g.setColor(new Color(252, 248, 240, 224));
            g.fillRoundRect(margin, cardY, cardW, cardH, arc, arc);
            g.setColor(new Color(165, 42, 42, 220));
            g.setStroke(new BasicStroke(Math.max(2f, cardH * 0.028f)));
            g.drawRoundRect(margin, cardY, cardW, cardH, arc, arc);

            drawStampTextBlock(
                    g,
                    margin + textInset,
                    cardY + Math.max(6, cardH / 10),
                    cardW - cardH - textInset - 8,
                    cardH - Math.max(10, cardH / 6),
                    locationLine,
                    metaLine,
                    FONT_MONO,
                    FONT_SANS,
                    new Color(42, 32, 28),
                    new Color(115, 46, 42));

            drawPostmarkSeal(g, margin + cardW - cardH / 2, cardY + cardH / 2,
                    Math.max(16, (int) (cardH * 0.36)), new Color(165, 42, 42));
        } finally {
            g.dispose();
        }
        return out;
    }

    private BufferedImage renderWeatherBanner(BufferedImage src, String locationLine, String metaLine) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = copyRgb(src);
        Graphics2D g = out.createGraphics();
        try {
            applyQualityHints(g);
            int barH = Math.max(46, Math.round(h * 0.13f));
            g.setPaint(new GradientPaint(0, h - barH, new Color(18, 34, 52, 35), 0, h, new Color(18, 34, 52, 210)));
            g.fillRect(0, h - barH, w, barH);

            int pad = Math.max(12, Math.round(w * 0.035f));
            drawStampTextBlock(
                    g,
                    pad,
                    h - barH + Math.max(6, barH / 8),
                    w - pad * 2,
                    barH - Math.max(10, barH / 6),
                    locationLine,
                    metaLine,
                    FONT_SANS,
                    FONT_MONO,
                    new Color(248, 250, 255),
                    new Color(195, 220, 245));
        } finally {
            g.dispose();
        }
        return out;
    }

    private BufferedImage renderMinimalistOverlay(BufferedImage src, String locationLine, String metaLine) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = copyRgb(src);
        Graphics2D g = out.createGraphics();
        try {
            applyQualityHints(g);
            int barH = Math.max(42, Math.round(h * 0.12f));
            g.setPaint(new GradientPaint(0, h - barH, new Color(0, 0, 0, 0), 0, h, new Color(0, 0, 0, 185)));
            g.fillRect(0, h - barH, w, barH);

            int pad = Math.max(12, Math.round(w * 0.035f));
            drawStampTextBlock(
                    g,
                    pad,
                    h - barH + Math.max(6, barH / 8),
                    w - pad * 2,
                    barH - Math.max(10, barH / 6),
                    locationLine,
                    metaLine,
                    FONT_SANS,
                    FONT_SANS,
                    new Color(255, 255, 255),
                    new Color(220, 220, 220));
        } finally {
            g.dispose();
        }
        return out;
    }

    private void drawStampTextBlock(
            Graphics2D g,
            int x,
            int y,
            int maxWidth,
            int boxHeight,
            String locationLine,
            String metaLine,
            String primaryFontPath,
            String secondaryFontPath,
            Color primaryColor,
            Color secondaryColor) {
        int safeWidth = Math.max(40, maxWidth);
        String primary = (locationLine != null && !locationLine.isBlank()) ? locationLine : "HANOI LENS";
        String secondary = (metaLine != null && !metaLine.isBlank()) ? metaLine : "";

        // Scale font size proportionally to image resolution (no small 28px ceiling that breaks 3000px+ phone photos)
        float primarySize = Math.max(12f, boxHeight * 0.34f);
        float secondarySize = Math.max(10f, boxHeight * 0.24f);

        Font primaryFont = loadFont(primaryFontPath, primarySize);
        g.setFont(primaryFont);
        FontMetrics pfm = g.getFontMetrics();
        String fittedPrimary = truncateToWidth(primary, pfm, safeWidth);
        g.setColor(primaryColor);

        if (secondary.isEmpty()) {
            int baseline = y + (boxHeight + pfm.getAscent() - pfm.getDescent()) / 2;
            g.drawString(fittedPrimary, x, baseline);
        } else {
            int primaryBaseline = y + Math.max(pfm.getAscent(), (int) (boxHeight * 0.44));
            g.drawString(fittedPrimary, x, primaryBaseline);

            Font secondaryFont = loadFont(secondaryFontPath, secondarySize);
            g.setFont(secondaryFont);
            FontMetrics sfm = g.getFontMetrics();
            String fittedSecondary = truncateToWidth(secondary, sfm, safeWidth);
            g.setColor(secondaryColor);
            int secondaryBaseline = primaryBaseline + Math.max(sfm.getAscent() + 2, (int) (boxHeight * 0.36));
            g.drawString(fittedSecondary, x, Math.min(y + boxHeight, secondaryBaseline));
        }
    }

    private void drawPostmarkSeal(Graphics2D g, int cx, int cy, int radius, Color color) {
        g.setColor(color);
        g.setStroke(new BasicStroke(Math.max(1.5f, radius * 0.09f)));
        g.drawOval(cx - radius, cy - radius, radius * 2, radius * 2);
        int inner = (int) Math.round(radius * 0.78);
        g.setStroke(new BasicStroke(Math.max(1f, radius * 0.04f)));
        g.drawOval(cx - inner, cy - inner, inner * 2, inner * 2);

        Font labelFont = loadFont(FONT_MONO, Math.max(7f, radius * 0.34f));
        g.setFont(labelFont);
        FontMetrics fm = g.getFontMetrics();
        String label = "HN";
        g.drawString(label, cx - fm.stringWidth(label) / 2, cy + (fm.getAscent() - fm.getDescent()) / 2);
    }

    private static String buildMetaLine(List<String> fields, Instant capturedAt, String weatherText) {
        List<String> parts = new ArrayList<>();
        if (fields.contains("CAPTURED_AT") && capturedAt != null) {
            parts.add(CAPTURE_FORMATTER.format(capturedAt));
        }
        if (fields.contains("WEATHER") && weatherText != null && !weatherText.isBlank()) {
            parts.add(weatherText.trim());
        }
        return String.join(" · ", parts);
    }

    private Font loadFont(String classpathResource, float size) {
        Font base = fontCache.computeIfAbsent(classpathResource, path -> {
            try (InputStream in = new ClassPathResource(path).getInputStream()) {
                return Font.createFont(Font.TRUETYPE_FONT, in);
            } catch (IOException | FontFormatException ex) {
                log.warn("Failed to load bundled stamp font, falling back to SansSerif: path={} exception={}",
                        path, ex.getClass().getSimpleName());
                return new Font(Font.SANS_SERIF, Font.PLAIN, 14);
            }
        });
        return base.deriveFont(Font.PLAIN, size);
    }

    private static BufferedImage toOpaqueRgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_RGB) {
            return src;
        }
        return copyRgb(src);
    }

    private static BufferedImage copyRgb(BufferedImage src) {
        BufferedImage rgb = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, src.getWidth(), src.getHeight());
            g.drawImage(src, 0, 0, null);
        } finally {
            g.dispose();
        }
        return rgb;
    }

    private static String truncateToWidth(String text, FontMetrics fm, int maxWidth) {
        if (fm.stringWidth(text) <= maxWidth || text.length() <= 3) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text);
        while (sb.length() > 3 && fm.stringWidth(sb + "…") > maxWidth) {
            sb.setLength(sb.length() - 1);
        }
        return sb + "…";
    }

    private static void applyQualityHints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }
}
