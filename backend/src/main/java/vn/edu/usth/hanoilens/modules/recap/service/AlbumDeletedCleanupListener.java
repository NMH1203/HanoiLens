package vn.edu.usth.hanoilens.modules.recap.service;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import vn.edu.usth.hanoilens.modules.media.MediaApi;
import vn.edu.usth.hanoilens.modules.recap.config.RecapAsyncConfig;

/**
 * Cleans up derived album export files from object storage after {@code DELETE /v1/albums/{id}}
 * commits. Never deletes original user photos (Task T49).
 */
@Component
public class AlbumDeletedCleanupListener {

    private final MediaApi mediaApi;

    public AlbumDeletedCleanupListener(MediaApi mediaApi) {
        this.mediaApi = mediaApi;
    }

    @Async(RecapAsyncConfig.RECAP_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAlbumDeleted(AlbumDeleted event) {
        if (event == null || event.derivedAssetUris() == null) {
            return;
        }
        for (String uri : event.derivedAssetUris()) {
            if (uri != null && !uri.isBlank()) {
                mediaApi.deleteStoredObject(uri);
            }
        }
    }
}
