package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.DestinationRef;
import vn.edu.usth.hanoilens.modules.destination.RecapNarrativeApi;
import vn.edu.usth.hanoilens.modules.destination.RecapNarrativeApi.NarrativeRequest;
import vn.edu.usth.hanoilens.modules.event.EventApi;
import vn.edu.usth.hanoilens.modules.event.EventApi.ActiveEventRef;
import vn.edu.usth.hanoilens.modules.media.MediaApi;
import vn.edu.usth.hanoilens.modules.media.MediaApi.VisitPhotoRef;
import vn.edu.usth.hanoilens.modules.media.PhotoReady;
import vn.edu.usth.hanoilens.modules.recap.config.RecapAsyncConfig;
import vn.edu.usth.hanoilens.modules.recap.service.RecapComposer.ComposedRecap;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRecapContext;
import vn.edu.usth.hanoilens.modules.visit.VisitEnded;

/**
 * Asynchronously transitions newly created, regenerated, recovered, or late-photo-refreshed recaps
 * from {@code PENDING} through {@code PROCESSING} to {@code READY} (or {@code FAILED}).
 * Failures here are strictly isolated from {@code visits} (Task T39, ARCHITECTURE.md §11.3 & §14).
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

    private static final int MAX_ACTIVE_EVENTS = 5;
    private static final Logger log = LoggerFactory.getLogger(RecapGenerationListener.class);

    private final RecapProcessingStateService stateService;
    private final VisitApi visitApi;
    private final DestinationApi destinationApi;
    private final EventApi eventApi;
    private final RecapNarrativeApi narrativeApi;
    private final MediaApi mediaApi;
    private final RecapComposer composer;
    private final ApplicationEventPublisher events;
    private final int photoWaitMaxAttempts;
    private final long photoWaitIntervalMs;
    private final Duration latePhotoRefreshWindow;

    public RecapGenerationListener(
            RecapProcessingStateService stateService,
            VisitApi visitApi,
            DestinationApi destinationApi,
            EventApi eventApi,
            RecapNarrativeApi narrativeApi,
            MediaApi mediaApi,
            RecapComposer composer,
            ApplicationEventPublisher events,
            @Value("${hanoilens.recap.photo-wait-max-attempts:10}") int photoWaitMaxAttempts,
            @Value("${hanoilens.recap.photo-wait-interval-ms:300}") long photoWaitIntervalMs,
            @Value("${hanoilens.recap.late-photo-refresh-window-minutes:60}") long latePhotoRefreshWindowMinutes) {
        this.stateService = stateService;
        this.visitApi = visitApi;
        this.destinationApi = destinationApi;
        this.eventApi = eventApi;
        this.narrativeApi = narrativeApi;
        this.mediaApi = mediaApi;
        this.composer = composer;
        this.events = events;
        this.photoWaitMaxAttempts = Math.max(0, photoWaitMaxAttempts);
        this.photoWaitIntervalMs = Math.max(0L, photoWaitIntervalMs);
        this.latePhotoRefreshWindow = Duration.ofMinutes(Math.max(1L, latePhotoRefreshWindowMinutes));
    }

    @Async(RecapAsyncConfig.RECAP_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onVisitEnded(VisitEnded event) {
        if (event.recapCreated()) {
            processRecap(event.userId(), event.visitId(), event.recapId());
        }
    }

    @Async(RecapAsyncConfig.RECAP_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRegenerateRequested(RecapRegenerateRequested event) {
        processRecap(event.userId(), event.visitId(), event.recapId());
    }

    /**
     * Reuses the recap regeneration pipeline when a visit's photo finishes async processing after
     * the initial bounded wait window (F4), refreshing only unedited {@code READY} journey recaps.
     */
    @Async(RecapAsyncConfig.RECAP_TASK_EXECUTOR)
    @EventListener
    public void onPhotoReady(PhotoReady event) {
        if (event == null || event.visitId() == null || event.userId() == null || event.photoId() == null) {
            return;
        }
        stateService.claimLatePhotoRefresh(
                event.userId(), event.visitId(), event.photoId(), latePhotoRefreshWindow)
                .ifPresent(recapId -> {
                    log.info("Refreshing unedited journey recap after late photo became READY: recapId={} photoId={}",
                            recapId, event.photoId());
                    processRecap(event.userId(), event.visitId(), recapId);
                });
    }

    @Async(RecapAsyncConfig.RECAP_TASK_EXECUTOR)
    public void processRecapAsync(UUID userId, UUID visitId, UUID recapId) {
        processRecap(userId, visitId, recapId);
    }

    void processRecap(UUID userId, UUID visitId, UUID recapId) {
        if (recapId == null) {
            return;
        }
        UUID token = UUID.randomUUID();
        try {
            if (!stateService.markProcessingIfPending(recapId, token)) {
                return;
            }
            if (visitId == null) {
                stateService.markFailed(recapId, token, CODE_VISIT_NOT_FOUND);
                return;
            }
            VisitRecapContext visitContext = visitApi.findVisitContext(userId, visitId).orElse(null);
            if (visitContext == null) {
                stateService.markFailed(recapId, token, CODE_VISIT_NOT_FOUND);
                log.warn("Recap generation failed: recapId={} errorCode={}", recapId, CODE_VISIT_NOT_FOUND);
                return;
            }

            // Wait briefly (bounded) if photos captured just before ending the visit are still PROCESSING.
            waitForInFlightPhotos(userId, visitId);

            DestinationRef destination = destinationApi.findPublishedDestination(visitContext.destinationId())
                    .orElse(null);
            String destinationName = destination != null ? destination.name() : null;
            String destinationSlug = destination != null ? destination.slug() : null;

            List<String> activeEventTitles = findActiveEventTitles(visitContext);
            List<VisitPhotoRef> readyPhotos = mediaApi.findReadyVisitPhotos(userId, visitId);

            ComposedRecap composed = composer.compose(
                    visitContext, destinationName, readyPhotos, activeEventTitles);
            String ragNarrative = narrativeApi.generateJourneyNarrative(new NarrativeRequest(
                            visitContext.destinationId(),
                            destinationSlug,
                            destinationName,
                            visitContext.unlockedLandmarkIds(),
                            composed.selectedPhotoIds().size(),
                            activeEventTitles,
                            visitContext.endNote()))
                    .orElse(null);

            String summary = ragNarrative != null && !ragNarrative.isBlank()
                    ? ragNarrative.trim() : composed.summaryText();
            if (stateService.markReady(recapId, token, summary, composed.selectedPhotoIds(), Instant.now())) {
                try {
                    refreshPhotosReadyDuringGeneration(userId, visitId, readyPhotos);
                } catch (RuntimeException ex) {
                    log.warn("Late photo reconciliation failed: recapId={} exception={}",
                            recapId, ex.getClass().getSimpleName());
                }
            }
        } catch (RuntimeException ex) {
            stateService.markFailed(recapId, token, CODE_GENERATION_FAILED);
            log.error("Async recap generation failed: recapId={} errorCode={} exception={}",
                    recapId, CODE_GENERATION_FAILED, ex.getClass().getSimpleName());
        }
    }

    private void refreshPhotosReadyDuringGeneration(UUID userId, UUID visitId, List<VisitPhotoRef> previous) {
        // A PhotoReady event can arrive while the recap is PROCESSING and be ignored.
        Set<UUID> previousIds = new HashSet<>();
        previous.forEach(photo -> previousIds.add(photo.id()));
        for (VisitPhotoRef photo : mediaApi.findReadyVisitPhotos(userId, visitId)) {
            if (!previousIds.contains(photo.id())) {
                stateService.claimLatePhotoRefresh(userId, visitId, photo.id(), latePhotoRefreshWindow)
                        .ifPresent(recapId -> events.publishEvent(new RecapRegenerateRequested(userId, visitId, recapId)));
                break;
            }
        }
    }

    private List<String> findActiveEventTitles(VisitRecapContext visitContext) {
        try {
            Instant windowStart = visitContext.startedAt() != null ? visitContext.startedAt() : Instant.now();
            Instant windowEnd = visitContext.endedAt() != null ? visitContext.endedAt() : windowStart;
            return eventApi.findApprovedEventsDuring(
                            visitContext.destinationId(), windowStart, windowEnd, MAX_ACTIVE_EVENTS).stream()
                    .map(ActiveEventRef::title)
                    .filter(title -> title != null && !title.isBlank())
                    .toList();
        } catch (RuntimeException ex) {
            log.warn("Active cultural events lookup failed during recap generation: visitId={} exception={}",
                    visitContext.visitId(), ex.getClass().getSimpleName());
            return List.of();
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
