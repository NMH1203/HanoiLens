package vn.edu.usth.hanoilens.modules.media.service;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoExport;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoExportRepository;

/**
 * Isolated {@code REQUIRES_NEW} fenced database transitions for async photo export rendering so DB
 * connections are never held open during S3 I/O or watermark rendering (Task T40).
 */
@Service
public class PhotoExportStateService {

    private final PhotoExportRepository exports;

    public PhotoExportStateService(PhotoExportRepository exports) {
        this.exports = exports;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markProcessingIfPending(UUID exportId, UUID token) {
        return exports.markProcessingIfPending(
                exportId, PhotoExport.STATUS_PENDING, PhotoExport.STATUS_PROCESSING, token, Instant.now()) > 0;
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public boolean isClaimedBy(UUID exportId, UUID token) {
        return exports.findById(exportId)
                .map(e -> e.isClaimedBy(token))
                .orElse(false);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean reclaimProcessingToPending(UUID exportId, Instant cutoff) {
        return exports.reclaimProcessingToPending(
                exportId, PhotoExport.STATUS_PROCESSING, PhotoExport.STATUS_PENDING, cutoff) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markReady(UUID exportId, UUID token, String exportedAssetUrl, Instant exportedAt) {
        if (exportedAssetUrl == null || exportedAssetUrl.isBlank()) {
            throw new IllegalArgumentException("exportedAssetUrl must not be blank.");
        }
        if (exportedAt == null) {
            throw new IllegalArgumentException("exportedAt must not be null.");
        }
        return exports.markReadyIfClaimed(
                exportId,
                PhotoExport.STATUS_PROCESSING,
                PhotoExport.STATUS_READY,
                token,
                exportedAssetUrl,
                exportedAt) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID exportId, UUID token, String errorCode) {
        exports.findByIdForUpdate(exportId).ifPresent(export -> {
            if (export.isClaimedBy(token)) {
                export.markFailed(errorCode);
                exports.save(export);
            }
        });
    }

    /** Marks a {@code PENDING} export as {@code FAILED} when recovery determines its source asset is gone. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailedIfPending(UUID exportId, String errorCode) {
        exports.findByIdForUpdate(exportId).ifPresent(export -> {
            if (PhotoExport.STATUS_PENDING.equals(export.getStatus())) {
                export.markFailed(errorCode);
                exports.save(export);
            }
        });
    }
}
