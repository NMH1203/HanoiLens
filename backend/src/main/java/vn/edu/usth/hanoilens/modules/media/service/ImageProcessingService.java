package vn.edu.usth.hanoilens.modules.media.service;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Iterator;
import java.util.Locale;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;

/**
 * Generates EXIF-stripped, orientation-normalized thumbnail and preview variants from uploaded image bytes
 * (SECURITY.md §6, Task T24):
 * <ol>
 *   <li>Validates &amp; decodes via {@link ImageValidationService} (magic bytes, limits, full decode).</li>
 *   <li>Reads EXIF Orientation (1–8) via {@code metadata-extractor} and rotates/flips upright.</li>
 *   <li>Resizes while preserving aspect ratio into clean {@code TYPE_INT_RGB} canvases (white matte for alpha).</li>
 *   <li>Re-encodes as clean JPEG with zero EXIF, GPS, device serial, XMP, IPTC, or embedded thumbnail metadata.</li>
 * </ol>
 */
@Service
public class ImageProcessingService {

    public static final String OUTPUT_CONTENT_TYPE = ImageValidationService.CONTENT_TYPE_JPEG;

    private static final Logger log = LoggerFactory.getLogger(ImageProcessingService.class);

    private final ImageValidationService validationService;
    private final MediaProperties mediaProperties;

    public ImageProcessingService(ImageValidationService validationService, MediaProperties mediaProperties) {
        this.validationService = validationService;
        this.mediaProperties = mediaProperties;
    }

    /**
     * Validates, normalizes EXIF orientation, resizes, and re-encodes thumbnail and preview variants
     * stripped of all original metadata.
     */
    public ProcessedVariants process(byte[] originalBytes, String declaredContentType) {
        ValidatedImage validated = validationService.validateAndDecode(originalBytes, declaredContentType);
        int orientation = readExifOrientation(originalBytes);
        BufferedImage upright = normalizeOrientation(validated.image(), orientation);

        BufferedImage thumbnail = resizeMaxDimension(upright, mediaProperties.getThumbnailMaxEdge());
        BufferedImage preview = resizeMaxDimension(upright, mediaProperties.getPreviewMaxEdge());

        double sharpnessScore = computeSharpnessScore(thumbnail);
        String perceptualHash = computePerceptualHash(thumbnail);

        float quality = mediaProperties.getJpegQuality();
        byte[] thumbnailBytes = encodeCleanJpeg(thumbnail, quality);
        byte[] previewBytes = encodeCleanJpeg(preview, quality);

        return new ProcessedVariants(
                thumbnailBytes, previewBytes, OUTPUT_CONTENT_TYPE, sharpnessScore, perceptualHash);
    }

    /**
     * Computes deterministic image sharpness via Variance of Laplacian on grayscale luminance.
     * Higher values indicate crisper edges; blurry or flat images score near {@code 0.0}.
     */
    double computeSharpnessScore(BufferedImage image) {
        if (image == null || image.getWidth() < 3 || image.getHeight() < 3) {
            return 0.0;
        }
        int w = image.getWidth();
        int h = image.getHeight();
        double[][] luma = new double[h][w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                luma[y][x] = rgbToLuma(image.getRGB(x, y));
            }
        }
        double sum = 0.0;
        double sumSq = 0.0;
        long count = 0;
        for (int y = 1; y < h - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                double lap = luma[y - 1][x] + luma[y + 1][x]
                        + luma[y][x - 1] + luma[y][x + 1]
                        - 4.0 * luma[y][x];
                sum += lap;
                sumSq += lap * lap;
                count++;
            }
        }
        if (count == 0) {
            return 0.0;
        }
        double mean = sum / count;
        double variance = Math.max(0.0, (sumSq / count) - (mean * mean));
        return Math.round(variance * 100.0) / 100.0;
    }

    /**
     * Computes a 64-bit grayscale difference hash (dHash) encoded as 16 lowercase hex characters
     * for privacy-safe, content-based near-duplicate detection in automatic recaps (T39).
     */
    String computePerceptualHash(BufferedImage image) {
        if (image == null || image.getWidth() < 2 || image.getHeight() < 2) {
            return null;
        }
        BufferedImage scaled = new BufferedImage(9, 8, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = scaled.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 9, 8);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(image, 0, 0, 9, 8, null);
        } finally {
            g.dispose();
        }
        long bits = 0L;
        int bitIndex = 0;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                double left = rgbToLuma(scaled.getRGB(x, y));
                double right = rgbToLuma(scaled.getRGB(x + 1, y));
                if (left > right) {
                    bits |= (1L << bitIndex);
                }
                bitIndex++;
            }
        }
        return String.format(Locale.ROOT, "%016x", bits);
    }

    private static double rgbToLuma(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return 0.299 * r + 0.587 * g + 0.114 * b;
    }

    int readExifOrientation(byte[] originalBytes) {
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(originalBytes));
            ExifIFD0Directory ifd0 = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
            if (ifd0 != null && ifd0.containsTag(ExifIFD0Directory.TAG_ORIENTATION)) {
                int orientation = ifd0.getInt(ExifIFD0Directory.TAG_ORIENTATION);
                if (orientation >= 1 && orientation <= 8) {
                    return orientation;
                }
            }
        } catch (Exception ex) {
            log.debug("Could not read EXIF orientation, falling back to default (1): {}", ex.getClass().getSimpleName());
        }
        return 1;
    }

    BufferedImage normalizeOrientation(BufferedImage src, int orientation) {
        if (orientation == 1) {
            return src;
        }

        int w = src.getWidth();
        int h = src.getHeight();
        int dstW = (orientation >= 5 && orientation <= 8) ? h : w;
        int dstH = (orientation >= 5 && orientation <= 8) ? w : h;

        AffineTransform tx = new AffineTransform();
        switch (orientation) {
            case 2 -> { // Flip horizontal
                tx.translate(w, 0);
                tx.scale(-1, 1);
            }
            case 3 -> { // Rotate 180°
                tx.translate(w, h);
                tx.rotate(Math.PI);
            }
            case 4 -> { // Flip vertical
                tx.translate(0, h);
                tx.scale(1, -1);
            }
            case 5 -> { // Transpose (flip horizontal + rotate 270° CW)
                tx.rotate(Math.PI / 2);
                tx.scale(1, -1);
            }
            case 6 -> { // Rotate 90° CW
                tx.translate(h, 0);
                tx.rotate(Math.PI / 2);
            }
            case 7 -> { // Transverse (flip horizontal + rotate 90° CW)
                tx.translate(h, w);
                tx.rotate(Math.PI / 2);
                tx.scale(-1, 1);
            }
            case 8 -> { // Rotate 270° CW (90° CCW)
                tx.translate(0, w);
                tx.rotate(-Math.PI / 2);
            }
            default -> {
                return src;
            }
        }

        BufferedImage dst = new BufferedImage(dstW, dstH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dst.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, dstW, dstH);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, tx, null);
        } finally {
            g.dispose();
        }
        return dst;
    }

    BufferedImage resizeMaxDimension(BufferedImage src, int maxEdge) {
        int srcW = src.getWidth();
        int srcH = src.getHeight();
        int longest = Math.max(srcW, srcH);

        int targetW;
        int targetH;
        if (longest <= maxEdge) {
            targetW = srcW;
            targetH = srcH;
        } else {
            double scale = (double) maxEdge / longest;
            targetW = Math.max(1, (int) Math.round(srcW * scale));
            targetH = Math.max(1, (int) Math.round(srcH * scale));
        }

        // Always draw into a fresh TYPE_INT_RGB canvas with white background so PNG alpha never
        // produces pink/corrupted colors or ImageIO JPEG writer failures.
        BufferedImage dst = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dst.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, targetW, targetH);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.drawImage(src, 0, 0, targetW, targetH, null);
        } finally {
            g.dispose();
        }
        return dst;
    }

    byte[] encodeCleanJpeg(BufferedImage rgbImage, float quality) {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new IllegalStateException("No JPEG ImageWriter available.");
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(quality);
            }
            // Passing null metadata & null thumbnails guarantees 100% EXIF/GPS/XMP/IPTC stripping.
            writer.write(null, new IIOImage(rgbImage, null, null), param);
            ios.flush();
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to encode derived JPEG image.", ex);
        } finally {
            writer.dispose();
        }
        return baos.toByteArray();
    }
}
