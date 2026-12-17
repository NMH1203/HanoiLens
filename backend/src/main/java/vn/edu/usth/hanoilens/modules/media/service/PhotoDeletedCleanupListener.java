package vn.edu.usth.hanoilens.modules.media.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaAsyncConfig;

/**
 * Asynchronously cleans up original and derived S3 objects after a photo deletion transaction
 * commits so rolled-back DB deletes never lose stored binaries and {@code DELETE /v1/photos/{id}}
 * does not block on storage I/O (Task T47).
 */
@Component
public class PhotoDeletedCleanupListener {

    private static final Logger log = LoggerFactory.getLogger(PhotoDeletedCleanupListener.class);

    private final S3StorageAdapter storageAdapter;

    public PhotoDeletedCleanupListener(S3StorageAdapter storageAdapter) {
        this.storageAdapter = storageAdapter;
    }

    @Async(MediaAsyncConfig.MEDIA_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPhotoDeleted(PhotoDeleted event) {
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
