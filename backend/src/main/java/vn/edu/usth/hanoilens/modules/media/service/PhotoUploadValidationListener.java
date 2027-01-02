package vn.edu.usth.hanoilens.modules.media.service;

import java.io.UncheckedIOException;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import software.amazon.awssdk.core.exception.SdkException;
import vn.edu.usth.hanoilens.modules.media.PhotoUploaded;
import vn.edu.usth.hanoilens.modules.media.PhotoValidated;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;

/**
 * Consumes {@link PhotoUploaded} events after upload completion commits, reads the stored object
 * with a strict byte ceiling, and runs {@link ImageValidationService} before any downstream
 * processing (Task T23, SECURITY.md TM-3.3).
 *
 * <p>Valid photos remain {@code PROCESSING} and emit {@link PhotoValidated} for downstream
 * thumbnail/EXIF workers (T24). Invalid or unreadable objects transition to {@code FAILED} with
 * a short machine-readable {@code processing_error_code} and are never forwarded downstream.
 */
@Component
public class PhotoUploadValidationListener {

    public static final String CODE_OBJECT_NOT_FOUND = "OBJECT_NOT_FOUND";
    public static final String CODE_STORAGE_READ_FAILED = "STORAGE_READ_FAILED";
    public static final String CODE_PROCESSING_FAILED = "PROCESSING_FAILED";

    private static final Logger log = LoggerFactory.getLogger(PhotoUploadValidationListener.class);

    private final PhotoRepository photos;
    private final S3StorageAdapter storageAdapter;
    private final MediaProperties mediaProperties;
    private final ImageValidationService imageValidationService;
    private final ApplicationEventPublisher events;

    public PhotoUploadValidationListener(
            PhotoRepository photos,
            S3StorageAdapter storageAdapter,
            MediaProperties mediaProperties,
            ImageValidationService imageValidationService,
            ApplicationEventPublisher events) {
        this.photos = photos;
        this.storageAdapter = storageAdapter;
        this.mediaProperties = mediaProperties;
        this.imageValidationService = imageValidationService;
        this.events = events;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPhotoUploaded(PhotoUploaded event) {
        Optional<Photo> existing = photos.findById(event.photoId());
        if (existing.isEmpty()) {
            log.warn("Skipping validation because photo record was not found: photoId={}", event.photoId());
            return;
        }

        Photo photo = existing.get();
        if (!Photo.STATUS_PROCESSING.equals(photo.getProcessingStatus())) {
            return;
        }

        ValidatedImage validated;
        try {
            Optional<byte[]> storedBytes = storageAdapter.getObjectBytes(
                    event.objectKey(), mediaProperties.getMaxFileBytes());
            if (storedBytes.isEmpty()) {
                failPhoto(photo, event.objectKey(), CODE_OBJECT_NOT_FOUND, "Stored object missing", false);
                return;
            }
            validated = imageValidationService.validateAndDecode(storedBytes.get(), event.contentType());
        } catch (ImageValidationException ex) {
            failPhoto(photo, event.objectKey(), ex.getErrorCode(), ex.getMessage(), true);
            return;
        } catch (SdkException | UncheckedIOException ex) {
            log.warn("Storage read failed during photo validation: photoId={} exception={}",
                    photo.getId(), ex.getClass().getSimpleName());
            failPhoto(photo, event.objectKey(), CODE_STORAGE_READ_FAILED, ex.getClass().getSimpleName(), false);
            return;
        } catch (RuntimeException ex) {
            log.error("Unexpected failure during photo validation: photoId={} exception={}",
                    photo.getId(), ex.getClass().getSimpleName());
            failPhoto(photo, event.objectKey(), CODE_PROCESSING_FAILED, ex.getClass().getSimpleName(), true);
            return;
        }

        events.publishEvent(new PhotoValidated(
                event.photoId(),
                event.uploadSessionId(),
                event.userId(),
                event.visitId(),
                event.destinationId(),
                event.objectKey(),
                validated.detectedContentType(),
                validated.width(),
                validated.height(),
                event.sizeBytes(),
                event.capturedAt(),
                event.locationPrecision()
        ));
    }

    private void failPhoto(Photo photo, String objectKey, String errorCode, String reason, boolean deleteStoredObject) {
        photo.markFailed(errorCode);
        photos.save(photo);
        log.warn("Photo rejected during upload validation: photoId={} errorCode={} reason={}",
                photo.getId(), errorCode, reason);

        if (deleteStoredObject) {
            try {
                storageAdapter.deleteObject(objectKey);
            } catch (RuntimeException ex) {
                log.warn("Best-effort cleanup failed for rejected photo: photoId={} exception={}",
                        photo.getId(), ex.getClass().getSimpleName());
            }
        }
    }
}
