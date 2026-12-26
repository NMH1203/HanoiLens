package vn.edu.usth.hanoilens.modules.media.service;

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
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoExport;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoVariant;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoExportRepository;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoVariantRepository;

/**
 * Periodically detects and resumes interrupted {@code PENDING}/{@code PROCESSING} photo exports
 * using atomic claim reclamation and token fencing (Task T40).
 */
@Service
public class PhotoExportRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(PhotoExportRecoveryService.class);
    private static final int RECOVERY_BATCH_SIZE = 20;
    private static final List<String> RECOVERABLE_STATUSES = List.of(
            PhotoExport.STATUS_PENDING,
            PhotoExport.STATUS_PROCESSING
    );

    private final PhotoExportRepository exports;
    private final PhotoRepository photos;
    private final PhotoVariantRepository variants;
    private final PhotoExportStateService stateService;
    private final ObjectProvider<PhotoExportListener> listenerProvider;
    private final boolean recoveryEnabled;
    private final Duration staleThreshold;

    public PhotoExportRecoveryService(
            PhotoExportRepository exports,
            PhotoRepository photos,
            PhotoVariantRepository variants,
            PhotoExportStateService stateService,
            ObjectProvider<PhotoExportListener> listenerProvider,
            @Value("${hanoilens.media.export-recovery-enabled:true}") boolean recoveryEnabled,
            @Value("${hanoilens.media.export-stale-threshold-seconds:120}") long staleThresholdSeconds) {
        this.exports = exports;
        this.photos = photos;
        this.variants = variants;
        this.stateService = stateService;
        this.listenerProvider = listenerProvider;
        this.recoveryEnabled = recoveryEnabled;
        this.staleThreshold = Duration.ofSeconds(Math.max(1L, staleThresholdSeconds));
    }

    @Scheduled(fixedDelayString = "${hanoilens.media.export-recovery-interval-ms:60000}")
    public void scheduledSweep() {
        if (!recoveryEnabled) {
            return;
        }
        recoverInterruptedExports(staleThreshold);
    }

    public int recoverInterruptedExports(Duration staleAfter) {
        PhotoExportListener listener = listenerProvider.getIfAvailable();
        if (listener == null) {
            return 0;
        }
        Instant cutoff = Instant.now().minus(staleAfter == null ? staleThreshold : staleAfter);
        List<PhotoExport> candidates = exports.findInterruptedExports(
                RECOVERABLE_STATUSES, cutoff, PageRequest.of(0, RECOVERY_BATCH_SIZE));

        int dispatched = 0;
        for (PhotoExport export : candidates) {
            if (PhotoExport.STATUS_PROCESSING.equals(export.getStatus())
                    && !stateService.reclaimProcessingToPending(export.getId(), cutoff)) {
                continue;
            }
            Photo photo = photos.findById(export.getPhotoId()).orElse(null);
            if (photo == null) {
                continue;
            }
            String sourceAssetUrl = photo.getOriginalAssetUrl();
            if (export.getSourceVariantId() != null) {
                PhotoVariant variant = variants.findById(export.getSourceVariantId()).orElse(null);
                if (variant == null || variant.getAssetUrl() == null || variant.getAssetUrl().isBlank()) {
                    stateService.markFailedIfPending(export.getId(), PhotoExportListener.CODE_SOURCE_NOT_FOUND);
                    log.warn("Marked interrupted photo export FAILED (missing source variant asset): exportId={}",
                            export.getId());
                    continue;
                }
                sourceAssetUrl = variant.getAssetUrl();
            }
            listener.processExportAsync(
                    export.getId(),
                    export.getUserId(),
                    sourceAssetUrl,
                    export.getStampStyle(),
                    export.getFields(),
                    export.getLocationDisplay(),
                    photo.getCapturedAt(),
                    export.getWeatherText(),
                    export.getQuality());
            dispatched++;
            log.info("Dispatched interrupted photo export for recovery: exportId={}", export.getId());
        }
        return dispatched;
    }
}
