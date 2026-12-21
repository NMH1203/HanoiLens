package vn.edu.usth.hanoilens.modules.media.service;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoVariant;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoVariantRepository;

/**
 * Isolated {@code REQUIRES_NEW} fenced database transitions for async photo edit rendering so DB
 * connections are never held open during S3 I/O or image rendering and reclaimed workers cannot
 * overwrite a newer worker's claim (Task T48).
 */
@Service
public class PhotoEditStateService {

    private final PhotoVariantRepository variants;

    public PhotoEditStateService(PhotoVariantRepository variants) {
        this.variants = variants;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markProcessingIfPending(UUID variantId, UUID token) {
        return variants.markProcessingIfPending(
                variantId, PhotoVariant.STATUS_PENDING, PhotoVariant.STATUS_PROCESSING, token, Instant.now()) > 0;
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public boolean isClaimedBy(UUID variantId, UUID token) {
        return variants.findById(variantId)
                .map(v -> v.isClaimedBy(token))
                .orElse(false);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean reclaimProcessingToPending(UUID variantId, Instant cutoff) {
        return variants.reclaimProcessingToPending(
                variantId, PhotoVariant.STATUS_PROCESSING, PhotoVariant.STATUS_PENDING, cutoff) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markReady(UUID variantId, UUID token, String assetUrl, Instant processedAt) {
        if (assetUrl == null || assetUrl.isBlank()) {
            throw new IllegalArgumentException("assetUrl must not be blank.");
        }
        if (processedAt == null) {
            throw new IllegalArgumentException("processedAt must not be null.");
        }
        return variants.markReadyIfClaimed(
                variantId,
                PhotoVariant.STATUS_PROCESSING,
                PhotoVariant.STATUS_READY,
                token,
                assetUrl,
                processedAt) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID variantId, UUID token, String errorCode, Instant processedAt) {
        variants.findByIdForUpdate(variantId).ifPresent(variant -> {
            if (variant.isClaimedBy(token)) {
                variant.markFailed(errorCode, processedAt);
                variants.save(variant);
            }
        });
    }
}
