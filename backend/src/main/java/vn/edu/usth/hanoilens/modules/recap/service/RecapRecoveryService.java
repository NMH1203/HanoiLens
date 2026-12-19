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
import vn.edu.usth.hanoilens.modules.recap.entity.Recap;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapRepository;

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
    private final ObjectProvider<RecapGenerationListener> listenerProvider;
    private final boolean recoveryEnabled;
    private final Duration staleThreshold;

    public RecapRecoveryService(
            RecapRepository recaps,
            RecapProcessingStateService stateService,
            ObjectProvider<RecapGenerationListener> listenerProvider,
            @Value("${hanoilens.recap.recovery-enabled:true}") boolean recoveryEnabled,
            @Value("${hanoilens.recap.stale-threshold-seconds:120}") long staleThresholdSeconds) {
        this.recaps = recaps;
        this.stateService = stateService;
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
     * Scans for stale {@code PENDING}/{@code PROCESSING} journey recaps older than {@code staleAfter}
     * and dispatches each non-in-flight recap back through the atomic worker pipeline.
     *
     * @return number of recaps dispatched for recovery
     */
    public int recoverInterruptedRecaps(Duration staleAfter) {
        RecapGenerationListener listener = listenerProvider.getIfAvailable();
        if (listener == null) {
            return 0;
        }
        Instant cutoff = Instant.now().minus(staleAfter == null ? staleThreshold : staleAfter);
        List<Recap> candidates = recaps.findInterruptedJourneyRecaps(
                RECOVERABLE_STATUSES, cutoff, PageRequest.of(0, RECOVERY_BATCH_SIZE));
        int dispatched = 0;
        for (Recap recap : candidates) {
            if (listener.isInFlight(recap.getId())) {
                continue;
            }
            if (Recap.STATUS_PROCESSING.equals(recap.getStatus())
                    && !stateService.reclaimProcessingToPending(recap.getId())) {
                // Another worker already transitioned this recap out of PROCESSING.
                continue;
            }
            listener.processRecapAsync(recap.getUserId(), recap.getVisitId(), recap.getId());
            dispatched++;
            log.info("Dispatched interrupted recap for recovery: recapId={}", recap.getId());
        }
        return dispatched;
    }
}
