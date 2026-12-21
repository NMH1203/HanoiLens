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
import vn.edu.usth.hanoilens.modules.media.entity.PhotoVariant;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoVariantRepository;

/**
 * Periodically detects and safely resumes interrupted {@code PENDING}/{@code PROCESSING} photo edit
 * variants (e.g. after an abrupt JVM restart), using atomic DB claim reclamation and token fencing
 * so originals are never modified and duplicate rendering cannot overwrite a newer claim (Task T48).
 */
@Service
public class PhotoEditRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(PhotoEditRecoveryService.class);
    private static final int RECOVERY_BATCH_SIZE = 20;
    private static final List<String> RECOVERABLE_STATUSES = List.of(
            PhotoVariant.STATUS_PENDING,
            PhotoVariant.STATUS_PROCESSING
    );

    private final PhotoVariantRepository variants;
    private final PhotoRepository photos;
    private final PhotoEditStateService stateService;
    private final ObjectProvider<PhotoEditListener> listenerProvider;
    private final boolean recoveryEnabled;
    private final Duration staleThreshold;

    public PhotoEditRecoveryService(
            PhotoVariantRepository variants,
            PhotoRepository photos,
            PhotoEditStateService stateService,
            ObjectProvider<PhotoEditListener> listenerProvider,
            @Value("${hanoilens.media.edit-recovery-enabled:true}") boolean recoveryEnabled,
            @Value("${hanoilens.media.edit-stale-threshold-seconds:120}") long staleThresholdSeconds) {
        this.variants = variants;
        this.photos = photos;
        this.stateService = stateService;
        this.listenerProvider = listenerProvider;
        this.recoveryEnabled = recoveryEnabled;
        this.staleThreshold = Duration.ofSeconds(Math.max(1L, staleThresholdSeconds));
    }

    @Scheduled(fixedDelayString = "${hanoilens.media.edit-recovery-interval-ms:60000}")
    public void scheduledSweep() {
        if (!recoveryEnabled) {
            return;
        }
        recoverInterruptedEdits(staleThreshold);
    }

    /**
     * Scans for stale {@code PENDING}/{@code PROCESSING} edit variants older than {@code staleAfter}
     * and dispatches each through the fenced async worker path.
     *
     * @return number of variants dispatched for recovery
     */
    public int recoverInterruptedEdits(Duration staleAfter) {
        PhotoEditListener listener = listenerProvider.getIfAvailable();
        if (listener == null) {
            return 0;
        }
        Instant cutoff = Instant.now().minus(staleAfter == null ? staleThreshold : staleAfter);
        List<PhotoVariant> candidates = variants.findInterruptedVariants(
                RECOVERABLE_STATUSES, cutoff, PageRequest.of(0, RECOVERY_BATCH_SIZE));

        int dispatched = 0;
        for (PhotoVariant variant : candidates) {
            if (PhotoVariant.STATUS_PROCESSING.equals(variant.getStatus())
                    && !stateService.reclaimProcessingToPending(variant.getId(), cutoff)) {
                // Another worker already transitioned or reclaimed this variant.
                continue;
            }
            Photo parent = photos.findById(variant.getPhotoId()).orElse(null);
            if (parent == null) {
                continue;
            }
            listener.processEditAsync(
                    variant.getId(),
                    variant.getPhotoId(),
                    variant.getUserId(),
                    parent.getOriginalAssetUrl(),
                    variant.getEditRecipe());
            dispatched++;
            log.info("Dispatched interrupted photo edit variant for recovery: variantId={}", variant.getId());
        }
        return dispatched;
    }
}
