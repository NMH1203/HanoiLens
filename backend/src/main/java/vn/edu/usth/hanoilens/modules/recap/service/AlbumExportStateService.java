package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumExport;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumExportRepository;

/**
 * Isolated {@code REQUIRES_NEW} state transitions for asynchronous {@code JPEG_ZIP}/{@code PDF}
 * album exports with claim-token fencing (Task T49).
 */
@Service
public class AlbumExportStateService {

    private final AlbumExportRepository albumExports;

    public AlbumExportStateService(AlbumExportRepository albumExports) {
        this.albumExports = albumExports;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markProcessingIfPending(UUID exportId, UUID claimToken) {
        return albumExports.markProcessingIfPending(
                exportId,
                AlbumExport.STATUS_PENDING,
                AlbumExport.STATUS_PROCESSING,
                claimToken,
                Instant.now()) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean reclaimProcessingToPending(UUID exportId, Instant cutoff) {
        return albumExports.reclaimProcessingToPending(
                exportId,
                AlbumExport.STATUS_PROCESSING,
                AlbumExport.STATUS_PENDING,
                cutoff) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markReady(UUID exportId, UUID claimToken, String exportedAssetUrl) {
        Optional<AlbumExport> exportOpt = albumExports.findByIdForUpdate(exportId);
        if (exportOpt.isEmpty()) {
            return false;
        }
        AlbumExport export = exportOpt.get();
        if (!AlbumExport.STATUS_PROCESSING.equals(export.getStatus())
                || !Objects.equals(claimToken, export.getProcessingToken())) {
            return false;
        }
        export.markReady(exportedAssetUrl, Instant.now());
        albumExports.save(export);
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID exportId, UUID claimToken, String errorCode) {
        albumExports.findByIdForUpdate(exportId).ifPresent(export -> {
            if (AlbumExport.STATUS_PROCESSING.equals(export.getStatus())
                    && Objects.equals(claimToken, export.getProcessingToken())) {
                export.markFailed(errorCode, Instant.now());
                albumExports.save(export);
            }
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailedIfPending(UUID exportId, String errorCode) {
        albumExports.findByIdForUpdate(exportId).ifPresent(export -> {
            if (AlbumExport.STATUS_PENDING.equals(export.getStatus())) {
                export.markFailed(errorCode, Instant.now());
                albumExports.save(export);
            }
        });
    }
}
