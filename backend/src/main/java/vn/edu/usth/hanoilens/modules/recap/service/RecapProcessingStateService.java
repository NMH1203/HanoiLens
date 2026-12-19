package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.recap.entity.Recap;
import vn.edu.usth.hanoilens.modules.recap.entity.RecapPhoto;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapPhotoRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapRepository;

/**
 * Isolated {@code REQUIRES_NEW} state transitions for asynchronous recap generation so errors or
 * rollbacks during recap creation never affect the committed visit transaction (Task T39).
 */
@Service
public class RecapProcessingStateService {

    private final RecapRepository recaps;
    private final RecapPhotoRepository recapPhotos;

    public RecapProcessingStateService(RecapRepository recaps, RecapPhotoRepository recapPhotos) {
        this.recaps = recaps;
        this.recapPhotos = recapPhotos;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markProcessingIfPending(UUID recapId) {
        return recaps.markProcessingIfPending(
                recapId, Recap.STATUS_PENDING, Recap.STATUS_PROCESSING) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean reclaimProcessingToPending(UUID recapId) {
        return recaps.reclaimProcessingToPending(
                recapId, Recap.STATUS_PROCESSING, Recap.STATUS_PENDING) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markReady(UUID recapId, String summaryText, List<UUID> selectedPhotoIds, Instant generatedAt) {
        Recap recap = recaps.findByIdForUpdate(recapId).orElse(null);
        if (recap == null || !Recap.STATUS_PROCESSING.equals(recap.getStatus())) {
            return;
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
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID recapId, String errorCode) {
        recaps.findById(recapId).ifPresent(recap -> {
            if (!Recap.STATUS_READY.equals(recap.getStatus())) {
                recap.markFailed(errorCode);
                recaps.save(recap);
            }
        });
    }
}
