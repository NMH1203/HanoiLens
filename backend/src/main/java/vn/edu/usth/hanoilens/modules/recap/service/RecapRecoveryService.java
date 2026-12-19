package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import vn.edu.usth.hanoilens.modules.recap.entity.Recap;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapRepository;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.AutoRecapPendingVisit;

/**
 * Periodically detects and safely resumes interrupted journey recaps stuck in {@code PENDING} or
 * {@code PROCESSING} (e.g. after an abrupt JVM restart), using atomic DB status transitions so two
 * workers can never process the same recap concurrently (Task T39).
 */
@Service
public class RecapRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(RecapRecoveryService.class);
    private static final int RECOVERY_BATCH_SIZE = 20;
    private static final List<String> RECOVERABLE_STATUSES = List.of(
            Recap.STATUS_PENDING,
            Recap.STATUS_PROCESSING
    );

    private final RecapRepository recaps;
    private final RecapProcessingStateService stateService;
    private final VisitApi visitApi;
    private final ObjectProvider<RecapGenerationListener> listenerProvider;
    private final boolean recoveryEnabled;
    private final Duration staleThreshold;

    public RecapRecoveryService(
            RecapRepository recaps,
            RecapProcessingStateService stateService,
            VisitApi visitApi,
            ObjectProvider<RecapGenerationListener> listenerProvider,
            @Value("${hanoilens.recap.recovery-enabled:true}") boolean recoveryEnabled,
            @Value("${hanoilens.recap.stale-threshold-seconds:120}") long staleThresholdSeconds) {
        this.recaps = recaps;
        this.stateService = stateService;
        this.visitApi = visitApi;
        this.listenerProvider = listenerProvider;
        this.recoveryEnabled = recoveryEnabled;
        this.staleThreshold = Duration.ofSeconds(Math.max(1L, staleThresholdSeconds));
    }

    @Scheduled(fixedDelayString = "${hanoilens.recap.recovery-interval-ms:60000}")
    public void scheduledSweep() {
        if (!recoveryEnabled) {
            return;
        }
        recoverInterruptedRecaps(staleThreshold);
    }

    /**
     * Recovers both:
     * <ol>
     *   <li>Ended visits with {@code auto_recap_pending = true} whose initial synchronous
     *       {@code PENDING} recap insert failed (F1) — creates the missing recap idempotently,
     *       clears the visit flag, and dispatches async generation.</li>
     *   <li>Stale {@code PENDING}/{@code PROCESSING} journey recaps older than {@code staleAfter}
     *       — reclaims abandoned claims atomically and dispatches async generation.</li>
     * </ol>
     *
     * @return number of recaps dispatched for recovery
     */
    public int recoverInterruptedRecaps(Duration staleAfter) {
        RecapGenerationListener listener = listenerProvider.getIfAvailable();
        if (listener == null) {
            return 0;
        }
        int dispatched = recoverMissingRecapCreations(listener);

        Instant cutoff = Instant.now().minus(staleAfter == null ? staleThreshold : staleAfter);
        List<Recap> candidates = recaps.findInterruptedJourneyRecaps(
                RECOVERABLE_STATUSES, cutoff, PageRequest.of(0, RECOVERY_BATCH_SIZE));
        for (Recap recap : candidates) {
            if (Recap.STATUS_PROCESSING.equals(recap.getStatus())
                    && !stateService.reclaimProcessingToPending(recap.getId(), cutoff)) {
                // Another worker already transitioned this recap out of PROCESSING.
                continue;
            }
            listener.processRecapAsync(recap.getUserId(), recap.getVisitId(), recap.getId());
            dispatched++;
            log.info("Dispatched interrupted recap for recovery: recapId={}", recap.getId());
        }
        return dispatched;
    }

    private int recoverMissingRecapCreations(RecapGenerationListener listener) {
        List<AutoRecapPendingVisit> missingVisits = visitApi.findVisitsPendingAutoRecap(RECOVERY_BATCH_SIZE);
        int dispatched = 0;
        for (AutoRecapPendingVisit visit : missingVisits) {
            try {
                Optional<UUID> recapId = stateService.ensurePendingJourneyRecap(visit.userId(), visit.visitId());
                if (recapId.isEmpty()) {
                    continue;
                }
                visitApi.markAutoRecapCreated(visit.visitId());
                listener.processRecapAsync(visit.userId(), visit.visitId(), recapId.get());
                dispatched++;
                log.info("Recovered missing journey recap creation: recapId={} visitId={}",
                        recapId.get(), visit.visitId());
            } catch (RuntimeException ex) {
                log.error("Failed to recover missing journey recap: visitId={} exception={}",
                        visit.visitId(), ex.getClass().getSimpleName());
            }
        }
        return dispatched;
    }
}
