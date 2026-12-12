package vn.edu.usth.hanoilens.modules.media.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.stereotype.Service;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;

/**
 * Validates untrusted image bytes through four defense-in-depth layers (SECURITY.md TM-3.3, Task T23):
 * <ol>
 *   <li>Byte size bounds (non-empty and &le; {@code hanoilens.media.max-file-bytes}).</li>
 *   <li>Magic-byte signature check (JPEG or PNG only) and consistency with declared MIME type.</li>
 *   <li>Header-only dimension &amp; pixel-count inspection before bitmap allocation (anti-decompression bomb).</li>
 *   <li>Full decode using the format-matched {@link ImageReader} with truncation &amp; warning checks.</li>
 * </ol>
 */
@Service
public class ImageValidationService {

    public static final String CONTENT_TYPE_JPEG = "image/jpeg";
    public static final String CONTENT_TYPE_PNG = "image/png";

    private static final byte[] JPEG_MAGIC = {
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF
    };

    private static final byte[] PNG_MAGIC = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    private static final byte[] PNG_IEND_CHUNK = {
            0x00, 0x00, 0x00, 0x00,
            0x49, 0x45, 0x4E, 0x44,
            (byte) 0xAE, 0x42, 0x60, (byte) 0x82
    };

    private final MediaProperties mediaProperties;

    public ImageValidationService(MediaProperties mediaProperties) {
        this.mediaProperties = mediaProperties;
    }

    /**
     * Validates and fully decodes untrusted image bytes.
     *
     * @param bytes raw uploaded bytes
     * @param declaredContentType optional client-declared MIME type (advisory; must match magic bytes if non-null)
     * @return validated and decoded image with verified format and dimensions
     * @throws ImageValidationException with a short machine error code if any validation layer fails
     */
    public ValidatedImage validateAndDecode(byte[] bytes, String declaredContentType) {
        // Layer 1: Byte size check
        if (bytes == null || bytes.length == 0) {
            throw ImageValidationException.invalidImage("Image payload is empty.");
        }
        if (bytes.length > mediaProperties.getMaxFileBytes()) {
            throw ImageValidationException.tooLarge("Image payload exceeds maximum allowed size.");
        }

        // Layer 2: Magic-byte verification and declared MIME consistency
        String detectedContentType = detectContentType(bytes);
        if (declaredContentType != null && !detectedContentType.equalsIgnoreCase(declaredContentType.trim())) {
            throw ImageValidationException.unsupportedMediaType(
                    "Declared content type does not match detected image signature.");
        }

        // Layer 3 & 4: Header-only dimension check (anti-decompression bomb) followed by full decode
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (iis == null) {
                throw ImageValidationException.invalidImage("Unable to open image input stream.");
            }

            Iterator<ImageReader> readers = ImageIO.getImageReadersByMIMEType(detectedContentType);
            if (!readers.hasNext()) {
                throw ImageValidationException.unsupportedMediaType(
                        "No image reader available for detected media type.");
            }

            ImageReader reader = readers.next();
            try {
                AtomicBoolean fatalWarning = new AtomicBoolean(false);
                reader.addIIOReadWarningListener((source, warning) -> {
                    if (isFatalDecodeWarning(warning)) {
                        fatalWarning.set(true);
                    }
                });
                reader.setInput(iis, true, true);

                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    throw ImageValidationException.invalidImage("Image dimensions must be positive.");
                }

                long totalPixels = (long) width * (long) height;
                if (width > mediaProperties.getMaxWidth()
                        || height > mediaProperties.getMaxHeight()
                        || totalPixels > mediaProperties.getMaxPixels()) {
                    throw ImageValidationException.dimensionsExceeded(
                            "Image dimensions or pixel count exceed configured limits.");
                }

                // Layer 4: Verify format terminator and perform full decode
                if (CONTENT_TYPE_JPEG.equals(detectedContentType) && !endsWithJpegEoi(bytes)) {
                    throw ImageValidationException.invalidImage("JPEG payload is truncated or has trailing data.");
                }
                if (CONTENT_TYPE_PNG.equals(detectedContentType) && !endsWithPngIend(bytes)) {
                    throw ImageValidationException.invalidImage("PNG payload is truncated or missing IEND chunk.");
                }

                BufferedImage decoded = reader.read(0);
                if (decoded == null || fatalWarning.get()) {
                    throw ImageValidationException.invalidImage("Image could not be cleanly decoded.");
                }
                if (decoded.getWidth() != width || decoded.getHeight() != height) {
                    throw ImageValidationException.invalidImage("Decoded image dimensions do not match header.");
                }

                return new ValidatedImage(decoded, detectedContentType, width, height);
            } finally {
                reader.dispose();
            }
        } catch (ImageValidationException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw ImageValidationException.invalidImage("Failed to decode image payload.", e);
        }
    }

    private static String detectContentType(byte[] bytes) {
        if (matchesPrefix(bytes, JPEG_MAGIC)) {
            return CONTENT_TYPE_JPEG;
        }
        if (matchesPrefix(bytes, PNG_MAGIC)) {
            return CONTENT_TYPE_PNG;
        }
        throw ImageValidationException.unsupportedMediaType(
                "Unsupported file signature; only JPEG and PNG images are allowed.");
    }

    private static boolean matchesPrefix(byte[] bytes, byte[] prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (bytes[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean endsWithJpegEoi(byte[] bytes) {
        // Tolerate benign trailing 0x00 padding emitted by some mobile camera JPEG encoders,
        // while still rejecting truncated streams and non-zero trailing polyglot payloads.
        int end = bytes.length;
        while (end > 2 && bytes[end - 1] == 0x00) {
            end--;
        }
        return end >= 4
                && bytes[end - 2] == (byte) 0xFF
                && bytes[end - 1] == (byte) 0xD9;
    }

    private static boolean isFatalDecodeWarning(String warning) {
        if (warning == null) {
            return true;
        }
        String lower = warning.toLowerCase(Locale.ROOT);
        return lower.contains("premature")
                || lower.contains("corrupt")
                || lower.contains("truncat")
                || lower.contains("unexpected")
                || lower.contains("eof")
                || lower.contains("invalid")
                || lower.contains("bad ")
                || lower.contains("extraneous");
    }

    private static boolean endsWithPngIend(byte[] bytes) {
        if (bytes.length < PNG_MAGIC.length + PNG_IEND_CHUNK.length) {
            return false;
        }
        int offset = bytes.length - PNG_IEND_CHUNK.length;
        for (int i = 0; i < PNG_IEND_CHUNK.length; i++) {
            if (bytes[offset + i] != PNG_IEND_CHUNK[i]) {
                return false;
            }
        }
        return true;
    }
}
