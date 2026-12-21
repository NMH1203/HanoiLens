package vn.edu.usth.hanoilens.modules.media.service;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoVariant;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoVariantRepository;

/**
 * Isolated {@code REQUIRES_NEW} database transitions for async photo edit rendering so DB
 * connections are never held open during S3 I/O or image rendering (Task T48).
 */
@Service
public class PhotoEditStateService {

    private final PhotoVariantRepository variants;

    public PhotoEditStateService(PhotoVariantRepository variants) {
        this.variants = variants;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markProcessingIfPending(UUID variantId) {
        return variants.markProcessingIfPending(
                variantId, PhotoVariant.STATUS_PENDING, PhotoVariant.STATUS_PROCESSING) > 0;
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public boolean isProcessing(UUID variantId) {
        return variants.findById(variantId)
                .map(v -> PhotoVariant.STATUS_PROCESSING.equals(v.getStatus()))
                .orElse(false);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markReady(UUID variantId, String assetUrl, Instant processedAt) {
        if (assetUrl == null || assetUrl.isBlank()) {
            throw new IllegalArgumentException("assetUrl must not be blank.");
        }
        if (processedAt == null) {
            throw new IllegalArgumentException("processedAt must not be null.");
        }
        return variants.markReadyIfProcessing(
                variantId,
                PhotoVariant.STATUS_PROCESSING,
                PhotoVariant.STATUS_READY,
                assetUrl,
                processedAt) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID variantId, String errorCode, Instant processedAt) {
        variants.findById(variantId).ifPresent(variant -> {
            if (PhotoVariant.STATUS_PROCESSING.equals(variant.getStatus())
                    || PhotoVariant.STATUS_PENDING.equals(variant.getStatus())) {
                variant.markFailed(errorCode, processedAt);
                variants.save(variant);
            }
        });
    }
}
