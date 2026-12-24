package vn.edu.usth.hanoilens.modules.media.service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaAsyncConfig;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoEditRequest;

/**
 * Asynchronously renders a non-destructive {@code EDIT} variant after {@link PhotoEditRequested}
 * commits (or via {@link PhotoEditRecoveryService}), uploads the EXIF-stripped JPEG under a
 * claim-scoped derived key without touching the immutable original, and transitions
 * {@code photo_variants.status} with token fencing (Task T48).
 */
@Component
@ConditionalOnProperty(
        name = "hanoilens.media.async-processing-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class PhotoEditListener {

    public static final String CODE_ORIGINAL_NOT_FOUND = "OBJECT_NOT_FOUND";
    public static final String CODE_EDIT_RENDER_FAILED = "EDIT_RENDER_FAILED";

    private static final Logger log = LoggerFactory.getLogger(PhotoEditListener.class);

    private final PhotoEditStateService stateService;
    private final S3StorageAdapter storageAdapter;
    private final MediaProperties mediaProperties;
    private final PhotoEditRenderer renderer;

    public PhotoEditListener(
            PhotoEditStateService stateService,
            S3StorageAdapter storageAdapter,
            MediaProperties mediaProperties,
            PhotoEditRenderer renderer) {
        this.stateService = stateService;
        this.storageAdapter = storageAdapter;
        this.mediaProperties = mediaProperties;
        this.renderer = renderer;
    }

    @Async(MediaAsyncConfig.MEDIA_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPhotoEditRequested(PhotoEditRequested event) {
        if (event == null || event.variantId() == null) {
            return;
        }
        processEdit(event.variantId(), event.photoId(), event.userId(), event.originalAssetUrl(), event.recipe());
    }

    @Async(MediaAsyncConfig.MEDIA_TASK_EXECUTOR)
    public void processEditAsync(
            UUID variantId,
            UUID photoId,
            UUID userId,
            String originalAssetUrl,
            PhotoEditRequest recipe) {
        processEdit(variantId, photoId, userId, originalAssetUrl, recipe);
    }

    void processEdit(
            UUID variantId,
            UUID photoId,
            UUID userId,
            String originalAssetUrl,
            PhotoEditRequest recipe) {
        if (variantId == null) {
            return;
        }
        UUID token = UUID.randomUUID();
        if (!stateService.markProcessingIfPending(variantId, token)) {
            return;
        }

        String editKey = buildEditDerivedKey(userId, photoId, variantId, token);
        boolean uploaded = false;
        try {
            String originalKey = storageAdapter.extractObjectKey(originalAssetUrl).orElse(null);
            if (originalKey == null || originalKey.isBlank()) {
                stateService.markFailed(variantId, token, CODE_ORIGINAL_NOT_FOUND, Instant.now());
                log.warn("Photo edit failed (invalid original URI): variantId={} errorCode={}",
                        variantId, CODE_ORIGINAL_NOT_FOUND);
                return;
            }

            Optional<byte[]> originalBytes = storageAdapter.getObjectBytes(
                    originalKey, mediaProperties.getMaxFileBytes());
            if (originalBytes.isEmpty()) {
                stateService.markFailed(variantId, token, CODE_ORIGINAL_NOT_FOUND, Instant.now());
                log.warn("Photo edit failed (original missing): variantId={} errorCode={}",
                        variantId, CODE_ORIGINAL_NOT_FOUND);
                return;
            }

            byte[] renderedJpeg = renderer.render(originalBytes.get(), recipe);

            // Skip S3 write if the parent photo was deleted or this claim was reclaimed during rendering.
            if (!stateService.isClaimedBy(variantId, token)) {
                return;
            }

            storageAdapter.putObjectBytes(editKey, renderedJpeg, PhotoEditRenderer.OUTPUT_CONTENT_TYPE);
            uploaded = true;

            boolean transitioned = stateService.markReady(
                    variantId,
                    token,
                    storageAdapter.getStorageUri(editKey),
                    Instant.now());
            if (!transitioned) {
                bestEffortDelete(variantId, editKey);
                log.info("Photo variant deleted or reclaimed before READY; cleaned up rendered asset: variantId={}",
                        variantId);
            }
        } catch (ImageValidationException ex) {
            if (uploaded) {
                bestEffortDelete(variantId, editKey);
            }
            stateService.markFailed(variantId, token, ex.getErrorCode(), Instant.now());
            log.warn("Photo edit rejected by validation: variantId={} errorCode={}",
                    variantId, ex.getErrorCode());
        } catch (RuntimeException ex) {
            if (uploaded) {
                bestEffortDelete(variantId, editKey);
            }
            stateService.markFailed(variantId, token, CODE_EDIT_RENDER_FAILED, Instant.now());
            log.error("Async photo edit failed: variantId={} errorCode={} exception={}",
                    variantId, CODE_EDIT_RENDER_FAILED, ex.getClass().getSimpleName());
        }
    }

    private void bestEffortDelete(UUID variantId, String key) {
        try {
            storageAdapter.deleteObject(key);
        } catch (RuntimeException cleanupEx) {
            log.warn("Best-effort cleanup of rendered edit asset failed: variantId={} exception={}",
                    variantId, cleanupEx.getClass().getSimpleName());
        }
    }

    static String buildEditDerivedKey(UUID userId, UUID photoId, UUID variantId, UUID claimToken) {
        return String.format("photos/%s/derived/%s/edit-%s-%s.jpg", userId, photoId, variantId, claimToken);
    }
}
