package vn.edu.usth.hanoilens.modules.media.service;

import java.util.Objects;

/**
 * EXIF-stripped, orientation-normalized derived image variants and deterministic quality signals
 * (Laplacian sharpness score + 64-bit dHash) produced from an uploaded photo (Tasks T24/T39).
 */
public record ProcessedVariants(
        byte[] thumbnailBytes,
        byte[] previewBytes,
        String outputContentType,
        Double sharpnessScore,
        String perceptualHash
) {
    public ProcessedVariants(byte[] thumbnailBytes, byte[] previewBytes, String outputContentType) {
        this(thumbnailBytes, previewBytes, outputContentType, null, null);
    }

    public ProcessedVariants {
        Objects.requireNonNull(thumbnailBytes, "thumbnailBytes must not be null");
        Objects.requireNonNull(previewBytes, "previewBytes must not be null");
        Objects.requireNonNull(outputContentType, "outputContentType must not be null");
        if (thumbnailBytes.length == 0 || previewBytes.length == 0) {
            throw new IllegalArgumentException("Derived image bytes must not be empty.");
        }
    }
}
