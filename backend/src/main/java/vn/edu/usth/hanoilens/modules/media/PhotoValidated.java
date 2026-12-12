package vn.edu.usth.hanoilens.modules.media;

import java.time.Instant;
import java.util.UUID;

/**
 * Spring application event published only after an uploaded photo passes magic-byte,
 * byte/dimension/pixel limit, and full-decode validation (Task T23).
 * Downstream processors (thumbnail generation, EXIF stripping, preview variants)
 * listen to this event instead of raw {@link PhotoUploaded}.
 */
public record PhotoValidated(
        UUID photoId,
        UUID uploadSessionId,
        UUID userId,
        UUID visitId,
        UUID destinationId,
        String objectKey,
        String detectedContentType,
        int width,
        int height,
        long sizeBytes,
        Instant capturedAt,
        String locationPrecision
) {
}
