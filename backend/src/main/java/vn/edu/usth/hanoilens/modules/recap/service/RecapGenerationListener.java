package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.DestinationRef;
import vn.edu.usth.hanoilens.modules.media.MediaApi;
import vn.edu.usth.hanoilens.modules.media.MediaApi.VisitPhotoRef;
import vn.edu.usth.hanoilens.modules.recap.config.RecapAsyncConfig;
import vn.edu.usth.hanoilens.modules.recap.service.RecapComposer.ComposedRecap;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRecapContext;
import vn.edu.usth.hanoilens.modules.visit.VisitEnded;

/**
 * Asynchronously transitions newly created, regenerated, or recovered recaps from {@code PENDING}
 * through {@code PROCESSING} to {@code READY} (or {@code FAILED}) after the triggering transaction
 * commits. Failures here are strictly isolated from {@code visits} (Task T39).
 */
@Component
@ConditionalOnProperty(
        name = "hanoilens.recap.async-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class RecapGenerationListener {

    public static final String CODE_VISIT_NOT_FOUND = "VISIT_NOT_FOUND";
    public static final String CODE_GENERATION_FAILED = "RECAP_GENERATION_FAILED";

    private static final Logger log = LoggerFactory.getLogger(RecapGenerationListener.class);

    private final RecapProcessingStateService stateService;
    private final VisitApi visitApi;
    private final DestinationApi destinationApi;
    private final MediaApi mediaApi;
    private final RecapComposer composer;
    private final int photoWaitMaxAttempts;
    private final long photoWaitIntervalMs;
    private final Set<UUID> inFlightRecaps = ConcurrentHashMap.newKeySet();

    public RecapGenerationListener(
            RecapProcessingStateService stateService,
            VisitApi visitApi,
            DestinationApi destinationApi,
            MediaApi mediaApi,
            RecapComposer composer,
            @Value("${hanoilens.recap.photo-wait-max-attempts:10}") int photoWaitMaxAttempts,
            @Value("${hanoilens.recap.photo-wait-interval-ms:300}") long photoWaitIntervalMs) {
        this.stateService = stateService;
        this.visitApi = visitApi;
        this.destinationApi = destinationApi;
        this.mediaApi = mediaApi;
        this.composer = composer;
        this.photoWaitMaxAttempts = Math.max(0, photoWaitMaxAttempts);
        this.photoWaitIntervalMs = Math.max(0L, photoWaitIntervalMs);
    }

    @Async(RecapAsyncConfig.RECAP_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onVisitEnded(VisitEnded event) {
        processRecap(event.userId(), event.visitId(), event.recapId());
    }

    @Async(RecapAsyncConfig.RECAP_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRegenerateRequested(RecapRegenerateRequested event) {
        processRecap(event.userId(), event.visitId(), event.recapId());
    }

    @Async(RecapAsyncConfig.RECAP_TASK_EXECUTOR)
    public void processRecapAsync(UUID userId, UUID visitId, UUID recapId) {
        processRecap(userId, visitId, recapId);
    }

    public boolean isInFlight(UUID recapId) {
        return recapId != null && inFlightRecaps.contains(recapId);
    }

    void processRecap(UUID userId, UUID visitId, UUID recapId) {
        if (recapId == null || !inFlightRecaps.add(recapId)) {
            return;
        }
        try {
            if (!stateService.markProcessingIfPending(recapId)) {
                return;
            }
            if (visitId == null) {
                stateService.markFailed(recapId, CODE_VISIT_NOT_FOUND);
                return;
            }
            VisitRecapContext visitContext = visitApi.findVisitContext(userId, visitId).orElse(null);
            if (visitContext == null) {
                stateService.markFailed(recapId, CODE_VISIT_NOT_FOUND);
                log.warn("Recap generation failed: recapId={} errorCode={}", recapId, CODE_VISIT_NOT_FOUND);
                return;
            }

            // Wait briefly (bounded) if photos captured just before ending the visit are still PROCESSING.
            waitForInFlightPhotos(userId, visitId);

            String destinationName = destinationApi.findPublishedDestination(visitContext.destinationId())
                    .map(DestinationRef::name)
                    .orElse(null);

            List<VisitPhotoRef> readyPhotos = mediaApi.findReadyVisitPhotos(userId, visitId);
            ComposedRecap composed = composer.compose(visitContext, destinationName, readyPhotos);

            stateService.markReady(recapId, composed.summaryText(), composed.selectedPhotoIds(), Instant.now());
        } catch (RuntimeException ex) {
            stateService.markFailed(recapId, CODE_GENERATION_FAILED);
            log.error("Async recap generation failed: recapId={} errorCode={} exception={}",
                    recapId, CODE_GENERATION_FAILED, ex.getClass().getSimpleName());
        } finally {
            inFlightRecaps.remove(recapId);
        }
    }

    private void waitForInFlightPhotos(UUID userId, UUID visitId) {
        for (int attempt = 0; attempt < photoWaitMaxAttempts; attempt++) {
            if (!mediaApi.hasInFlightVisitPhotos(userId, visitId)) {
                return;
            }
            if (photoWaitIntervalMs <= 0L) {
                continue;
            }
            try {
                Thread.sleep(photoWaitIntervalMs);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
