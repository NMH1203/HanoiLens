package vn.edu.usth.hanoilens.modules.media.service;

import java.awt.image.BufferedImage;
import java.util.Objects;

/**
 * Decoded and security-validated image payload ready for downstream thumbnailing
 * and metadata stripping (Task T24).
 */
public record ValidatedImage(
        BufferedImage image,
        String detectedContentType,
        int width,
        int height
) {
    public ValidatedImage {
        Objects.requireNonNull(image, "image must not be null");
        Objects.requireNonNull(detectedContentType, "detectedContentType must not be null");
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Image dimensions must be positive.");
        }
    }
}
