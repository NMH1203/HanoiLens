package vn.edu.usth.hanoilens.modules.media.service;

import java.util.UUID;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoEditRequest;

/**
 * Internal domain event published after a {@code PENDING} photo edit variant is persisted,
 * triggering asynchronous server-side rendering after transaction commit (Task T48).
 */
record PhotoEditRequested(
        UUID variantId,
        UUID photoId,
        UUID userId,
        String originalAssetUrl,
        PhotoEditRequest recipe
) {
}
