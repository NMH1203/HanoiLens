package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import vn.edu.usth.hanoilens.modules.recap.entity.Album;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumExport;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumExportRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapRepository;

/**
 * Periodically detects and resumes interrupted {@code PENDING}/{@code PROCESSING} album
 * compositions and album exports using atomic claim reclamation and token fencing (Task T49).
 */
@Service
public class AlbumRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(AlbumRecoveryService.class);
    private static final int RECOVERY_BATCH_SIZE = 20;
    private static final List<String> RECOVERABLE_STATUSES = List.of(
            Album.STATUS_PENDING,
            Album.STATUS_PROCESSING
    );

    private final AlbumRepository albums;
    private final AlbumExportRepository albumExports;
    private final RecapRepository recaps;
    private final AlbumStateService albumStateService;
    private final AlbumExportStateService exportStateService;
    private final ObjectProvider<AlbumComposeListener> composeListenerProvider;
    private final ObjectProvider<AlbumExportListener> exportListenerProvider;
    private final boolean recoveryEnabled;
    private final Duration staleThreshold;

    public AlbumRecoveryService(
            AlbumRepository albums,
            AlbumExportRepository albumExports,
            RecapRepository recaps,
            AlbumStateService albumStateService,
            AlbumExportStateService exportStateService,
            ObjectProvider<AlbumComposeListener> composeListenerProvider,
            ObjectProvider<AlbumExportListener> exportListenerProvider,
            @Value("${hanoilens.recap.recovery-enabled:true}") boolean recoveryEnabled,
            @Value("${hanoilens.recap.stale-threshold-seconds:120}") long staleThresholdSeconds) {
        this.albums = albums;
        this.albumExports = albumExports;
        this.recaps = recaps;
        this.albumStateService = albumStateService;
        this.exportStateService = exportStateService;
        this.composeListenerProvider = composeListenerProvider;
        this.exportListenerProvider = exportListenerProvider;
        this.recoveryEnabled = recoveryEnabled;
        this.staleThreshold = Duration.ofSeconds(Math.max(1L, staleThresholdSeconds));
    }

    @Scheduled(fixedDelayString = "${hanoilens.recap.recovery-interval-ms:60000}")
    public void scheduledSweep() {
        if (!recoveryEnabled) {
            return;
        }
        recoverInterruptedAlbums(staleThreshold);
        recoverInterruptedExports(staleThreshold);
    }

    public int recoverInterruptedAlbums(Duration staleAfter) {
        AlbumComposeListener listener = composeListenerProvider.getIfAvailable();
        if (listener == null) {
            return 0;
        }
        Instant cutoff = Instant.now().minus(staleAfter == null ? staleThreshold : staleAfter);
        List<Album> candidates = albums.findInterruptedAlbums(
                RECOVERABLE_STATUSES, cutoff, PageRequest.of(0, RECOVERY_BATCH_SIZE));
        int dispatched = 0;
        for (Album album : candidates) {
            if (Album.STATUS_PROCESSING.equals(album.getStatus())
                    && !albumStateService.reclaimProcessingToPending(album.getId(), cutoff)) {
                continue;
            }
            listener.composeAlbumAsync(album.getId(), album.getUserId());
            dispatched++;
            log.info("Dispatched interrupted album composition for recovery: albumId={}", album.getId());
        }
        return dispatched;
    }

    public int recoverInterruptedExports(Duration staleAfter) {
        AlbumExportListener listener = exportListenerProvider.getIfAvailable();
        if (listener == null) {
            return 0;
        }
        Instant cutoff = Instant.now().minus(staleAfter == null ? staleThreshold : staleAfter);
        List<AlbumExport> candidates = albumExports.findInterruptedExports(
                RECOVERABLE_STATUSES, cutoff, PageRequest.of(0, RECOVERY_BATCH_SIZE));
        int dispatched = 0;
        for (AlbumExport export : candidates) {
            if (AlbumExport.STATUS_PROCESSING.equals(export.getStatus())
                    && !exportStateService.reclaimProcessingToPending(export.getId(), cutoff)) {
                continue;
            }
            boolean targetExists = (export.getAlbumId() != null && albums.existsById(export.getAlbumId()))
                    || (export.getRecapId() != null && recaps.existsById(export.getRecapId()));
            if (!targetExists) {
                exportStateService.markFailedIfPending(export.getId(), AlbumExportListener.CODE_ALBUM_NOT_FOUND);
                log.warn("Marked interrupted album export FAILED (missing target album): exportId={}", export.getId());
                continue;
            }
            listener.processExportAsync(export.getId(), export.getUserId());
            dispatched++;
            log.info("Dispatched interrupted album export for recovery: exportId={}", export.getId());
        }
        return dispatched;
    }
}
