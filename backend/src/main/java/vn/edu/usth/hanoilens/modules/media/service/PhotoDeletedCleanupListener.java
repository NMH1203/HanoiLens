package vn.edu.usth.hanoilens.modules.media.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;

/**
 * Cleans up original and derived S3 objects after a photo deletion transaction commits so
 * rolled-back DB deletes never lose stored binaries (Task T47).
 */
@Component
class PhotoDeletedCleanupListener {

    private static final Logger log = LoggerFactory.getLogger(PhotoDeletedCleanupListener.class);

    private final S3StorageAdapter storageAdapter;

    PhotoDeletedCleanupListener(S3StorageAdapter storageAdapter) {
        this.storageAdapter = storageAdapter;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    void onPhotoDeleted(PhotoDeleted event) {
        if (event.storageUris() == null || event.storageUris().isEmpty()) {
            return;
        }
        for (String uri : event.storageUris()) {
            storageAdapter.extractObjectKey(uri).ifPresent(key -> {
                try {
                    storageAdapter.deleteObject(key);
                } catch (RuntimeException ex) {
                    log.warn("Best-effort S3 cleanup failed after photo deletion: photoId={} exception={}",
                            event.photoId(), ex.getClass().getSimpleName());
                }
            });
        }
    }
}
