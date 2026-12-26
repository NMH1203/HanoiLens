package vn.edu.usth.hanoilens.modules.media.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Internal domain event published after a {@code PENDING} photo export record is persisted,
 * triggering asynchronous Journey Stamp rendering after transaction commit (Task T40).
 */
record PhotoExportRequested(
        UUID exportId,
        UUID photoId,
        UUID userId,
        String sourceAssetUrl,
        String stampStyle,
        List<String> fields,
        String locationDisplay,
        Instant capturedAt,
        String weatherText,
        int quality
) {
}
