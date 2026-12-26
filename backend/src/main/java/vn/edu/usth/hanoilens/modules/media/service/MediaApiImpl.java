package vn.edu.usth.hanoilens.modules.media.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.media.MediaApi;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.S3Properties;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;

@Service
@Transactional(readOnly = true)
class MediaApiImpl implements MediaApi {

    private final PhotoRepository photos;
    private final PhotoExportService photoExportService;
    private final S3StorageAdapter storageAdapter;
    private final S3Properties s3Properties;

    MediaApiImpl(
            PhotoRepository photos,
            PhotoExportService photoExportService,
            S3StorageAdapter storageAdapter,
            S3Properties s3Properties) {
        this.photos = photos;
        this.photoExportService = photoExportService;
        this.storageAdapter = storageAdapter;
        this.s3Properties = s3Properties;
    }

    @Override
    public List<VisitPhotoRef> findReadyVisitPhotos(UUID userId, UUID visitId) {
        return photos.findReadyByVisitIdAndUserIdOrderByCapturedAtAscIdAsc(visitId, userId).stream()
                .map(p -> new VisitPhotoRef(
                        p.getId(),
                        p.getCapturedAt(),
                        p.getLandmarkId(),
                        p.getSharpnessScore(),
                        p.getPerceptualHash()))
                .toList();
    }

    @Override
    public boolean hasInFlightVisitPhotos(UUID userId, UUID visitId) {
        return photos.existsByVisitIdAndUserIdAndProcessingStatusIn(
                visitId, userId, List.of(Photo.STATUS_PENDING, Photo.STATUS_PROCESSING));
    }

    @Override
    public Map<UUID, String> signPhotoPreviewUrls(UUID userId, Collection<UUID> photoIds) {
        if (photoIds == null || photoIds.isEmpty()) {
            return Map.of();
        }
        Set<UUID> uniqueIds = new HashSet<>(photoIds);
        List<Photo> owned = photos.findByUserIdAndIdIn(userId, uniqueIds);
        Map<UUID, String> result = new HashMap<>();
        for (Photo photo : owned) {
            // Prefer EXIF-stripped PREVIEW variant, fall back to EXIF-stripped THUMBNAIL; never expose original.
            String derivedUri = (photo.getPreviewAssetUrl() != null && !photo.getPreviewAssetUrl().isBlank())
                    ? photo.getPreviewAssetUrl()
                    : photo.getThumbnailAssetUrl();
            if (derivedUri != null && !derivedUri.isBlank()) {
                String signed = storageAdapter.toPresignedGetUrl(derivedUri, s3Properties.getPresignedExpiryDuration());
                if (signed != null && !signed.isBlank() && !signed.startsWith("s3://")) {
                    result.put(photo.getId(), signed);
                }
            }
        }
        return result;
    }

    @Override
    public boolean allOwnedByUser(UUID userId, Collection<UUID> photoIds) {
        if (photoIds == null || photoIds.isEmpty()) {
            return true;
        }
        Set<UUID> uniqueIds = new HashSet<>(photoIds);
        return photos.findByUserIdAndIdIn(userId, uniqueIds).size() == uniqueIds.size();
    }

    @Override
    public boolean allReadyForRecap(UUID userId, UUID requiredVisitId, Collection<UUID> photoIds) {
        if (photoIds == null || photoIds.isEmpty()) {
            return true;
        }
        Set<UUID> uniqueIds = new HashSet<>(photoIds);
        List<Photo> owned = photos.findByUserIdAndIdIn(userId, uniqueIds);
        if (owned.size() != uniqueIds.size()) {
            return false;
        }
        for (Photo photo : owned) {
            if (!Photo.STATUS_READY.equals(photo.getProcessingStatus())) {
                return false;
            }
            boolean hasDerived = (photo.getPreviewAssetUrl() != null && !photo.getPreviewAssetUrl().isBlank())
                    || (photo.getThumbnailAssetUrl() != null && !photo.getThumbnailAssetUrl().isBlank());
            if (!hasDerived) {
                return false;
            }
            if (requiredVisitId != null && !requiredVisitId.equals(photo.getVisitId())) {
                return false;
            }
        }
        return true;
    }

    @Override
    public Optional<ExportView> findPhotoExport(UUID userId, UUID exportId) {
        return photoExportService.findExport(userId, exportId);
    }
}
