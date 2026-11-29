package vn.edu.usth.hanoilens.modules.media;

import java.time.Instant;
import java.util.UUID;

/**
 * Spring application event published when an upload session is successfully completed.
 * Consumed asynchronously by thumbnail, EXIF-stripping, and preview processors.
 */
public record PhotoUploaded(
        UUID photoId,
        UUID uploadSessionId,
        UUID userId,
        UUID visitId,
        UUID destinationId,
        String objectKey,
        String contentType,
        long sizeBytes,
        Instant capturedAt,
        String locationPrecision
) {
}
