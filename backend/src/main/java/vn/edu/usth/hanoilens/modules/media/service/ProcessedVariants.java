package vn.edu.usth.hanoilens.modules.media.service;

import java.util.Objects;

/**
 * EXIF-stripped, orientation-normalized derived image variants produced from an uploaded photo (Task T24).
 */
public record ProcessedVariants(
        byte[] thumbnailBytes,
        byte[] previewBytes,
        String outputContentType
) {
    public ProcessedVariants {
        Objects.requireNonNull(thumbnailBytes, "thumbnailBytes must not be null");
        Objects.requireNonNull(previewBytes, "previewBytes must not be null");
        Objects.requireNonNull(outputContentType, "outputContentType must not be null");
        if (thumbnailBytes.length == 0 || previewBytes.length == 0) {
            throw new IllegalArgumentException("Derived image bytes must not be empty.");
        }
    }
}
