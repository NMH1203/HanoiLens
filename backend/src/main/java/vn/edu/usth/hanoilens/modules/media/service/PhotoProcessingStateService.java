package vn.edu.usth.hanoilens.modules.media.service;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;

/**
 * Performs short, isolated {@code REQUIRES_NEW} database state transitions for async photo processing
 * so database connections are never held open during S3 I/O or image resizing (Task T24).
 */
@Service
public class PhotoProcessingStateService {

    private final PhotoRepository photos;

    public PhotoProcessingStateService(PhotoRepository photos) {
        this.photos = photos;
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public boolean isProcessing(UUID photoId) {
        return photos.findById(photoId)
                .map(photo -> Photo.STATUS_PROCESSING.equals(photo.getProcessingStatus()))
                .orElse(false);
    }

    /**
     * Atomically transitions a photo from {@code PROCESSING} to {@code READY}.
     *
     * @return {@code true} if the photo still existed in {@code PROCESSING} and was transitioned
     *         to {@code READY}; {@code false} if it was deleted or already transitioned.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markReady(UUID photoId, String thumbnailAssetUrl, String previewAssetUrl, Instant processedAt) {
        return markReady(photoId, thumbnailAssetUrl, previewAssetUrl, processedAt, null, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markReady(
            UUID photoId,
            String thumbnailAssetUrl,
            String previewAssetUrl,
            Instant processedAt,
            Double sharpnessScore,
            String perceptualHash) {
        if (thumbnailAssetUrl == null || thumbnailAssetUrl.isBlank()) {
            throw new IllegalArgumentException("thumbnailAssetUrl must not be blank.");
        }
        if (processedAt == null) {
            throw new IllegalArgumentException("processedAt must not be null.");
        }
        int updated = photos.markReadyIfProcessing(
                photoId,
                Photo.STATUS_PROCESSING,
                Photo.STATUS_READY,
                thumbnailAssetUrl,
                previewAssetUrl,
                processedAt,
                sharpnessScore,
                perceptualHash
        );
        return updated > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID photoId, String errorCode, Instant processedAt) {
        photos.findById(photoId).ifPresent(photo -> {
            if (Photo.STATUS_PROCESSING.equals(photo.getProcessingStatus())) {
                photo.markFailed(errorCode, processedAt);
                photos.save(photo);
            }
        });
    }
}
