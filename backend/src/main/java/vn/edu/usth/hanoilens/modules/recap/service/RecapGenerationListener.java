package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * Asynchronously transitions newly created or regenerated recaps from {@code PENDING} through
 * {@code PROCESSING} to {@code READY} (or {@code FAILED}) after the triggering transaction commits.
 * Failures here are strictly isolated from {@code visits} (Task T39).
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

    public RecapGenerationListener(
            RecapProcessingStateService stateService,
            VisitApi visitApi,
            DestinationApi destinationApi,
            MediaApi mediaApi,
            RecapComposer composer) {
        this.stateService = stateService;
        this.visitApi = visitApi;
        this.destinationApi = destinationApi;
        this.mediaApi = mediaApi;
        this.composer = composer;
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

    void processRecap(UUID userId, UUID visitId, UUID recapId) {
        if (recapId == null || !stateService.markProcessingIfPending(recapId)) {
            return;
        }
        try {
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
        }
    }
}
