package vn.edu.usth.hanoilens.modules.media;

import java.time.Instant;
import java.util.UUID;

/**
 * Spring application event published when asynchronous photo processing completes and the photo
 * transitions atomically to {@code READY} with derived EXIF-stripped assets (Tasks T24/T39).
 */
public record PhotoReady(
        UUID photoId,
        UUID userId,
        UUID visitId,
        Instant readyAt
) {
}
