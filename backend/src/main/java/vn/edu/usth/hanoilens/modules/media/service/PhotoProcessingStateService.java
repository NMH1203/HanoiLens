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

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markReady(UUID photoId, String thumbnailAssetUrl, String previewAssetUrl, Instant processedAt) {
        photos.findById(photoId).ifPresent(photo -> {
            if (Photo.STATUS_PROCESSING.equals(photo.getProcessingStatus())) {
                photo.markReady(thumbnailAssetUrl, previewAssetUrl, processedAt);
                photos.save(photo);
            }
        });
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
