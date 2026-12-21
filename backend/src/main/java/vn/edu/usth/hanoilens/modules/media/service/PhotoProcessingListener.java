package vn.edu.usth.hanoilens.modules.media.service;

import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import vn.edu.usth.hanoilens.modules.media.PhotoReady;
import vn.edu.usth.hanoilens.modules.media.PhotoValidated;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaAsyncConfig;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;

/**
 * Asynchronously generates EXIF-stripped, orientation-normalized thumbnail and preview variants
 * after upload validation succeeds ({@link PhotoValidated}), uploads derived assets under separate
 * keys without modifying the immutable original, and transitions the photo to {@code READY} (Task T24).
 */
@Component
@ConditionalOnProperty(
        name = "hanoilens.media.async-processing-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class PhotoProcessingListener {

    public static final String CODE_PROCESSING_FAILED = PhotoUploadValidationListener.CODE_PROCESSING_FAILED;

    private static final Logger log = LoggerFactory.getLogger(PhotoProcessingListener.class);

    private final PhotoProcessingStateService stateService;
    private final S3StorageAdapter storageAdapter;
    private final MediaProperties mediaProperties;
    private final ImageProcessingService processingService;
    private final ApplicationEventPublisher events;

    public PhotoProcessingListener(
            PhotoProcessingStateService stateService,
            S3StorageAdapter storageAdapter,
            MediaProperties mediaProperties,
            ImageProcessingService processingService,
            ApplicationEventPublisher events) {
        this.stateService = stateService;
        this.storageAdapter = storageAdapter;
        this.mediaProperties = mediaProperties;
        this.processingService = processingService;
        this.events = events;
    }

    @Async(MediaAsyncConfig.MEDIA_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPhotoValidated(PhotoValidated event) {
        if (!stateService.isProcessing(event.photoId())) {
            return;
        }

        String thumbKey = buildDerivedKey(event.userId().toString(), event.photoId().toString(), "thumb.jpg");
        String previewKey = buildDerivedKey(event.userId().toString(), event.photoId().toString(), "preview.jpg");
        boolean thumbUploaded = false;
        boolean previewUploaded = false;

        try {
            Optional<byte[]> originalBytes = storageAdapter.getObjectBytes(
                    event.objectKey(), mediaProperties.getMaxFileBytes());
            if (originalBytes.isEmpty()) {
                stateService.markFailed(
                        event.photoId(), PhotoUploadValidationListener.CODE_OBJECT_NOT_FOUND, Instant.now());
                log.warn("Async photo processing failed: photoId={} errorCode={}",
                        event.photoId(), PhotoUploadValidationListener.CODE_OBJECT_NOT_FOUND);
                return;
            }

            ProcessedVariants variants = processingService.process(
                    originalBytes.get(), event.detectedContentType());

            // Fast-path guard: skip S3 uploads if the photo was deleted during download/decode/resize.
            if (!stateService.isProcessing(event.photoId())) {
                return;
            }

            storageAdapter.putObjectBytes(thumbKey, variants.thumbnailBytes(), variants.outputContentType());
            thumbUploaded = true;
            storageAdapter.putObjectBytes(previewKey, variants.previewBytes(), variants.outputContentType());
            previewUploaded = true;

            Instant readyAt = Instant.now();
            boolean transitioned = stateService.markReady(
                    event.photoId(),
                    storageAdapter.getStorageUri(thumbKey),
                    storageAdapter.getStorageUri(previewKey),
                    readyAt,
                    variants.sharpnessScore(),
                    variants.perceptualHash()
            );
            if (!transitioned) {
                cleanupPartialDerivedObjects(event.photoId(), thumbKey, thumbUploaded, previewKey, previewUploaded);
                log.info("Photo deleted or no longer processing before READY; cleaned up derived objects: photoId={}",
                        event.photoId());
            } else {
                events.publishEvent(new PhotoReady(event.photoId(), event.userId(), event.visitId(), readyAt));
            }
        } catch (ImageValidationException ex) {
            cleanupPartialDerivedObjects(event.photoId(), thumbKey, thumbUploaded, previewKey, previewUploaded);
            stateService.markFailed(event.photoId(), ex.getErrorCode(), Instant.now());
            log.warn("Async photo processing rejected: photoId={} errorCode={}",
                    event.photoId(), ex.getErrorCode());
        } catch (RuntimeException ex) {
            cleanupPartialDerivedObjects(event.photoId(), thumbKey, thumbUploaded, previewKey, previewUploaded);
            stateService.markFailed(event.photoId(), CODE_PROCESSING_FAILED, Instant.now());
            log.error("Async photo processing failed: photoId={} errorCode={} exception={}",
                    event.photoId(), CODE_PROCESSING_FAILED, ex.getClass().getSimpleName());
        }
    }

    private void cleanupPartialDerivedObjects(
            java.util.UUID photoId, String thumbKey, boolean thumbUploaded, String previewKey, boolean previewUploaded) {
        if (thumbUploaded) {
            bestEffortDelete(photoId, thumbKey);
        }
        if (previewUploaded) {
            bestEffortDelete(photoId, previewKey);
        }
    }

    private void bestEffortDelete(java.util.UUID photoId, String key) {
        try {
            storageAdapter.deleteObject(key);
        } catch (RuntimeException cleanupEx) {
            log.warn("Best-effort cleanup of partial derived object failed: photoId={} exception={}",
                    photoId, cleanupEx.getClass().getSimpleName());
        }
    }

    static String buildDerivedKey(String userId, String photoId, String variantFileName) {
        return String.format("photos/%s/derived/%s/%s", userId, photoId, variantFileName);
    }
}
