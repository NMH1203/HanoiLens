package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.recap.entity.Recap;
import vn.edu.usth.hanoilens.modules.recap.entity.RecapPhoto;
import vn.edu.usth.hanoilens.modules.recap.entity.RecapPhotoId;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapPhotoRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapRepository;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Isolated {@code REQUIRES_NEW} state transitions for asynchronous recap generation so errors or
 * rollbacks during recap creation never affect the committed visit transaction (Task T39).
 */
@Service
public class RecapProcessingStateService {

    private final RecapRepository recaps;
    private final RecapPhotoRepository recapPhotos;
    private final JdbcTemplate jdbc;

    public RecapProcessingStateService(
            RecapRepository recaps,
            RecapPhotoRepository recapPhotos,
            JdbcTemplate jdbc) {
        this.recaps = recaps;
        this.recapPhotos = recapPhotos;
        this.jdbc = jdbc;
    }

    /**
     * Idempotently creates the missing {@code PENDING} journey recap for an ended visit whose
     * initial synchronous insert failed. Guarded by {@code uq_recaps_visit_destination} so concurrent
     * recovery sweeps can never create duplicate journey recaps for the same visit (Task T39).
     *
     * @return the recap ID (either newly created or already existing)
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<UUID> ensurePendingJourneyRecap(UUID userId, UUID visitId) {
        UUID candidateId = Ids.newId();
        jdbc.update("""
                INSERT INTO recaps (id, user_id, visit_id, recap_type, status, created_at)
                VALUES (?, ?, ?, 'JOURNEY', 'PENDING', now())
                ON CONFLICT (visit_id) WHERE recap_type = 'JOURNEY' AND visit_id IS NOT NULL DO NOTHING
                """, candidateId, userId, visitId);
        return recaps.findByVisitIdAndUserId(visitId, userId).map(Recap::getId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markProcessingIfPending(UUID recapId, UUID token) {
        return recaps.markProcessingIfPending(
                recapId, Recap.STATUS_PENDING, Recap.STATUS_PROCESSING, token, Instant.now()) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean reclaimProcessingToPending(UUID recapId, Instant cutoff) {
        return recaps.reclaimProcessingToPending(
                recapId, Recap.STATUS_PROCESSING, Recap.STATUS_PENDING, cutoff) > 0;
    }

    /**
     * Atomically transitions an unedited {@code READY} journey recap back to {@code PENDING} when a
     * late photo for the same visit completes processing after the initial bounded wait window (F4).
     * Never overwrites recaps that the user has already customized via {@code PATCH}.
     *
     * @return the recap ID if refreshed, or empty if no automatic refresh should occur
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<UUID> claimLatePhotoRefresh(
            UUID userId, UUID visitId, UUID photoId, Duration refreshWindow) {
        if (userId == null || visitId == null || photoId == null) {
            return Optional.empty();
        }
        Recap recap = recaps.findByVisitIdAndUserId(visitId, userId).orElse(null);
        if (recap == null
                || !Recap.TYPE_JOURNEY.equals(recap.getRecapType())
                || !Recap.STATUS_READY.equals(recap.getStatus())
                || recap.isUserEdited()) {
            return Optional.empty();
        }
        if (refreshWindow != null && !refreshWindow.isNegative() && !refreshWindow.isZero()) {
            Instant earliest = Instant.now().minus(refreshWindow);
            if (recap.getCreatedAt() != null && recap.getCreatedAt().isBefore(earliest)) {
                return Optional.empty();
            }
        }
        if (recapPhotos.existsById(new RecapPhotoId(recap.getId(), photoId))) {
            return Optional.empty();
        }
        int updated = recaps.resetToPendingIfReadyAndUnedited(
                recap.getId(), Recap.STATUS_READY, Recap.STATUS_PENDING);
        return updated > 0 ? Optional.of(recap.getId()) : Optional.empty();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markReady(UUID recapId, UUID token, String summaryText, List<UUID> selectedPhotoIds, Instant generatedAt) {
        Recap recap = recaps.findByIdForUpdate(recapId).orElse(null);
        if (recap == null || !recap.isClaimedBy(token)) {
            return false;
        }
        recapPhotos.deleteByRecapId(recapId);
        if (selectedPhotoIds != null && !selectedPhotoIds.isEmpty()) {
            int order = 1;
            for (UUID photoId : selectedPhotoIds) {
                recapPhotos.save(new RecapPhoto(recapId, photoId, order++));
            }
        }
        recap.markReady(summaryText, generatedAt);
        recaps.save(recap);
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID recapId, UUID token, String errorCode) {
        recaps.findByIdForUpdate(recapId).ifPresent(recap -> {
            if (recap.isClaimedBy(token)) {
                recap.markFailed(errorCode);
                recaps.save(recap);
            }
        });
    }
}
