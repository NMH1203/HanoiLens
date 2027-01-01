package vn.edu.usth.hanoilens.modules.media.service;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.AdjustmentsDto;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CaptionLayerDto;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CropDto;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoEditRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.StickerLayerDto;
import vn.edu.usth.hanoilens.modules.media.service.EditCatalogueService.ResolvedSticker;
import vn.edu.usth.hanoilens.modules.media.service.StampArtworkLoader.LoadedArtwork;

/**
 * Pure server-side non-destructive photo edit renderer (Task T48, API.md §8, SECURITY.md §6):
 * <ol>
 *   <li>Validates &amp; decodes original bytes via {@link ImageValidationService} and normalizes EXIF Orientation.</li>
 *   <li>Applies normalized crop and rotation.</li>
 *   <li>Applies curated {@code colorPreset} before manual {@code adjustments}.</li>
 *   <li>Composites ordered stickers (including unlocked landmark stamps) and Vietnamese-capable captions.</li>
 *   <li>Re-encodes into a fresh {@code TYPE_INT_RGB} JPEG with 100% GPS/device EXIF stripped.</li>
 * </ol>
 */
@Service
public class PhotoEditRenderer {

    public static final String OUTPUT_CONTENT_TYPE = ImageValidationService.CONTENT_TYPE_JPEG;

    private static final Logger log = LoggerFactory.getLogger(PhotoEditRenderer.class);
    private static final String DEFAULT_STICKER_TEXT_FONT = "media/fonts/DroidSans.ttf";
    private static final String DEFAULT_STAMP_LABEL_FONT = "media/fonts/DroidSerif-Bold.ttf";

    private final ImageValidationService validationService;
    private final ImageProcessingService imageProcessingService;
    private final EditCatalogueService catalogueService;
    private final StampArtworkLoader artworkLoader;
    private final MediaProperties mediaProperties;

    private final Map<String, Font> fontCache = new ConcurrentHashMap<>();

    public PhotoEditRenderer(
            ImageValidationService validationService,
            ImageProcessingService imageProcessingService,
            EditCatalogueService catalogueService,
            StampArtworkLoader artworkLoader,
            MediaProperties mediaProperties) {
        this.validationService = validationService;
        this.imageProcessingService = imageProcessingService;
        this.catalogueService = catalogueService;
        this.artworkLoader = artworkLoader;
        this.mediaProperties = mediaProperties;
    }

    public byte[] render(byte[] originalBytes, PhotoEditRequest recipe) {
        ValidatedImage validated = validationService.validateAndDecode(originalBytes, null);
        int orientation = imageProcessingService.readExifOrientation(originalBytes);
        BufferedImage canvas = toOpaqueRgb(
                imageProcessingService.normalizeOrientation(validated.image(), orientation));

        if (recipe != null) {
            if (recipe.crop() != null) {
                canvas = applyCrop(canvas, recipe.crop());
            }
            if (recipe.rotationDegrees() != null && Math.abs(recipe.rotationDegrees()) > 1e-4) {
                canvas = applyRotation(canvas, recipe.rotationDegrees());
            }
            if (recipe.colorPreset() != null && !recipe.colorPreset().isBlank()) {
                applyColorPreset(canvas, recipe.colorPreset());
            }
            if (recipe.adjustments() != null) {
                applyAdjustments(canvas, recipe.adjustments());
            }
            if (recipe.stickers() != null && !recipe.stickers().isEmpty()) {
                drawStickers(canvas, recipe.stickers());
            }
            if (recipe.captions() != null && !recipe.captions().isEmpty()) {
                drawCaptions(canvas, recipe.captions());
            }
        }

        return imageProcessingService.encodeCleanJpeg(canvas, mediaProperties.getJpegQuality());
    }

    private BufferedImage toOpaqueRgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_RGB) {
            return src;
        }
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

    private BufferedImage applyCrop(BufferedImage src, CropDto crop) {
        int w = src.getWidth();
        int h = src.getHeight();
        int x = clampInt((int) Math.round(crop.x() * w), 0, Math.max(0, w - 1));
        int y = clampInt((int) Math.round(crop.y() * h), 0, Math.max(0, h - 1));
        int cw = clampInt((int) Math.round(crop.width() * w), 1, Math.max(1, w - x));
        int ch = clampInt((int) Math.round(crop.height() * h), 1, Math.max(1, h - y));

        BufferedImage cropped = new BufferedImage(cw, ch, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = cropped.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, cw, ch, x, y, x + cw, y + ch, null);
        } finally {
            g.dispose();
        }
        return cropped;
    }

    private BufferedImage applyRotation(BufferedImage src, double degrees) {
        int w = src.getWidth();
        int h = src.getHeight();
        double norm = ((degrees % 360.0) + 360.0) % 360.0;
        boolean swapAxes = Math.abs(norm - 90.0) < 1e-3 || Math.abs(norm - 270.0) < 1e-3;
        int dstW = swapAxes ? h : w;
        int dstH = swapAxes ? w : h;

        BufferedImage rotated = new BufferedImage(dstW, dstH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rotated.createGraphics();
        try {
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, dstW, dstH);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            AffineTransform tx = new AffineTransform();
            tx.translate(dstW / 2.0, dstH / 2.0);
            tx.rotate(Math.toRadians(degrees));
            tx.translate(-w / 2.0, -h / 2.0);
            g.drawImage(src, tx, null);
        } finally {
            g.dispose();
        }
        return rotated;
    }

    private void applyColorPreset(BufferedImage img, String presetId) {
        int w = img.getWidth();
        int h = img.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;

                int nr = r;
                int ng = g;
                int nb = b;
                switch (presetId) {
                    case EditCatalogueService.PRESET_HANOI_FILM -> {
                        nr = clampByte(r * 1.07 + 8.0);
                        ng = clampByte(g * 1.02 + 4.0);
                        nb = clampByte(b * 0.91 + 10.0);
                    }
                    case EditCatalogueService.PRESET_SEPIA_1990 -> {
                        double sr = 0.393 * r + 0.769 * g + 0.189 * b;
                        double sg = 0.349 * r + 0.686 * g + 0.168 * b;
                        double sb = 0.272 * r + 0.534 * g + 0.131 * b;
                        nr = clampByte(r * 0.25 + sr * 0.75);
                        ng = clampByte(g * 0.25 + sg * 0.75);
                        nb = clampByte(b * 0.25 + sb * 0.75);
                    }
                    case EditCatalogueService.PRESET_FADED_POSTCARD -> {
                        double gray = 0.299 * r + 0.587 * g + 0.114 * b;
                        nr = clampByte(18.0 + (r * 0.78 + gray * 0.22) * 0.88 + 6.0);
                        ng = clampByte(16.0 + (g * 0.78 + gray * 0.22) * 0.87 + 3.0);
                        nb = clampByte(14.0 + (b * 0.78 + gray * 0.22) * 0.84);
                    }
                    default -> {
                        return;
                    }
                }
                img.setRGB(x, y, (nr << 16) | (ng << 8) | nb);
            }
        }
    }

    private void applyAdjustments(BufferedImage img, AdjustmentsDto adj) {
        double exposure = adj.exposure() != null ? adj.exposure() : 0.0;
        double highlights = adj.highlights() != null ? adj.highlights() : 0.0;
        double shadows = adj.shadows() != null ? adj.shadows() : 0.0;
        double temperature = adj.temperature() != null ? adj.temperature() : 0.0;

        if (Math.abs(exposure) < 1e-4 && Math.abs(highlights) < 1e-4
                && Math.abs(shadows) < 1e-4 && Math.abs(temperature) < 1e-4) {
            return;
        }

        double expScale = Math.pow(2.0, exposure * 0.8);
        int w = img.getWidth();
        int h = img.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = img.getRGB(x, y);
                double r = ((rgb >> 16) & 0xFF) * expScale;
                double g = ((rgb >> 8) & 0xFF) * expScale;
                double b = (rgb & 0xFF) * expScale;

                double luma = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
                if (luma > 0.5 && Math.abs(highlights) >= 1e-4) {
                    double delta = highlights * 60.0 * ((luma - 0.5) * 2.0);
                    r += delta;
                    g += delta;
                    b += delta;
                } else if (luma < 0.5 && Math.abs(shadows) >= 1e-4) {
                    double delta = shadows * 60.0 * ((0.5 - luma) * 2.0);
                    r += delta;
                    g += delta;
                    b += delta;
                }

                if (Math.abs(temperature) >= 1e-4) {
                    r += temperature * 28.0;
                    b -= temperature * 28.0;
                }

                int nr = clampByte(r);
                int ng = clampByte(g);
                int nb = clampByte(b);
                img.setRGB(x, y, (nr << 16) | (ng << 8) | nb);
            }
        }
    }

    private void drawStickers(BufferedImage canvas, List<StickerLayerDto> stickers) {
        Graphics2D g = canvas.createGraphics();
        try {
            applyQualityHints(g);
            int w = canvas.getWidth();
            int h = canvas.getHeight();
            double baseSize = Math.max(32.0, 0.18 * Math.min(w, h));

            for (StickerLayerDto layer : stickers) {
                ResolvedSticker resolved = catalogueService.resolveSticker(layer.stickerId()).orElse(null);
                if (resolved == null) {
                    continue;
                }
                LoadedArtwork loaded = artworkLoader.load(resolved);
                if (loaded == null || loaded.image() == null) {
                    continue;
                }
                BufferedImage stickerImg = loaded.image();
                int drawSize = Math.max(16, (int) Math.round(baseSize * layer.effectiveScale()));
                double cx = layer.x() * w;
                double cy = layer.y() * h;

                AffineTransform saved = g.getTransform();
                try {
                    g.translate(cx, cy);
                    g.rotate(Math.toRadians(layer.effectiveRotationDegrees()));
                    g.drawImage(stickerImg, -drawSize / 2, -drawSize / 2, drawSize, drawSize, null);

                    String overlayText = null;
                    if (resolved.allowsText() && layer.text() != null && !layer.text().isBlank()) {
                        overlayText = layer.text().trim();
                    } else if ("STAMP".equals(resolved.type()) && !loaded.customArtwork()
                            && resolved.label() != null && !resolved.label().isBlank()) {
                        overlayText = resolved.label().trim();
                    }

                    if (overlayText != null) {
                        String fontResource = "STAMP".equals(resolved.type())
                                ? DEFAULT_STAMP_LABEL_FONT
                                : DEFAULT_STICKER_TEXT_FONT;
                        float fontSize = Math.max(10f, drawSize * 0.13f);
                        Font font = loadFont(fontResource, fontSize);
                        g.setFont(font);
                        FontMetrics fm = g.getFontMetrics();
                        String fitted = truncateToWidth(overlayText, fm, (int) (drawSize * 0.82));
                        int textW = fm.stringWidth(fitted);
                        int textY = (fm.getAscent() - fm.getDescent()) / 2;
                        g.setColor("DATE".equals(resolved.type())
                                ? new Color(245, 232, 205)
                                : new Color(165, 32, 32));
                        g.drawString(fitted, -textW / 2, textY);
                    }
                } finally {
                    g.setTransform(saved);
                }
            }
        } finally {
            g.dispose();
        }
    }

    private void drawCaptions(BufferedImage canvas, List<CaptionLayerDto> captions) {
        Graphics2D g = canvas.createGraphics();
        try {
            applyQualityHints(g);
            int w = canvas.getWidth();
            int h = canvas.getHeight();
            double minEdge = Math.min(w, h);

            for (CaptionLayerDto caption : captions) {
                String fontResource = catalogueService.resolveCaptionFontResource(caption.fontId())
                        .orElse(DEFAULT_STICKER_TEXT_FONT);
                float fontSize = Math.max(12f, (float) (0.045 * minEdge * caption.effectiveScale()));
                Font font = loadFont(fontResource, fontSize);
                Color textColor = parseHexColor(caption.effectiveColor());

                double x = caption.x() * w;
                double y = caption.y() * h;

                AffineTransform saved = g.getTransform();
                try {
                    g.translate(x, y);
                    g.rotate(Math.toRadians(caption.effectiveRotationDegrees()));
                    g.setFont(font);
                    String text = caption.text().trim();
                    FontMetrics fm = g.getFontMetrics(font);
                    double textW = fm.stringWidth(text);
                    double ascent = fm.getAscent();
                    double descent = fm.getDescent();
                    double textH = ascent + descent;
                    double drawX = -textW / 2.0;
                    double baselineY = (ascent - descent) / 2.0;

                    String bgHex = caption.effectiveBackgroundColor();
                    if (bgHex != null) {
                        Color baseBg = parseHexColor(bgHex);
                        Color pillColor = new Color(baseBg.getRed(), baseBg.getGreen(), baseBg.getBlue(), 242);
                        double padX = Math.max(8.0, fontSize * 0.42);
                        double padY = Math.max(5.0, fontSize * 0.24);
                        double cornerRadius = Math.max(6.0, fontSize * 0.28);
                        RoundRectangle2D pill = new RoundRectangle2D.Double(
                                -textW / 2.0 - padX,
                                -textH / 2.0 - padY,
                                textW + padX * 2.0,
                                textH + padY * 2.0,
                                cornerRadius * 2.0,
                                cornerRadius * 2.0);
                        g.setColor(pillColor);
                        g.fill(pill);
                    } else {
                        // Soft shadow for legibility on bright skies or dark foliage.
                        g.setColor(new Color(0, 0, 0, 120));
                        g.drawString(text, (float) (drawX + 2.0), (float) (baselineY + 2.0));
                    }
                    g.setColor(textColor);
                    g.drawString(text, (float) drawX, (float) baselineY);
                } finally {
                    g.setTransform(saved);
                }
            }
        } finally {
            g.dispose();
        }
    }

    private Font loadFont(String classpathResource, float size) {
        Font base = fontCache.computeIfAbsent(classpathResource, path -> {
            try (InputStream in = new ClassPathResource(path).getInputStream()) {
                return Font.createFont(Font.TRUETYPE_FONT, in);
            } catch (IOException | FontFormatException ex) {
                log.warn("Failed to load bundled caption font, falling back to SansSerif: path={} exception={}",
                        path, ex.getClass().getSimpleName());
                return new Font(Font.SANS_SERIF, Font.PLAIN, 16);
            }
        });
        return base.deriveFont(Font.PLAIN, size);
    }

    private static Color parseHexColor(String hex) {
        try {
            return Color.decode(hex);
        } catch (NumberFormatException ex) {
            return Color.WHITE;
        }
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

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int clampByte(double value) {
        return Math.max(0, Math.min(255, (int) Math.round(value)));
    }
}
