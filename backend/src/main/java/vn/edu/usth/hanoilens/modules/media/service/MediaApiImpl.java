package vn.edu.usth.hanoilens.modules.media.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.media.MediaApi;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.config.S3Properties;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;

@Service
class MediaApiImpl implements MediaApi {

    private static final Logger log = LoggerFactory.getLogger(MediaApiImpl.class);

    private final PhotoRepository photos;
    private final PhotoExportService photoExportService;
    private final S3StorageAdapter storageAdapter;
    private final S3Properties s3Properties;
    private final MediaProperties mediaProperties;

    MediaApiImpl(
            PhotoRepository photos,
            PhotoExportService photoExportService,
            S3StorageAdapter storageAdapter,
            S3Properties s3Properties,
            MediaProperties mediaProperties) {
        this.photos = photos;
        this.photoExportService = photoExportService;
        this.storageAdapter = storageAdapter;
        this.s3Properties = s3Properties;
        this.mediaProperties = mediaProperties;
    }

    @Override
    @Transactional(readOnly = true)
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
    @Transactional(readOnly = true)
    public boolean hasInFlightVisitPhotos(UUID userId, UUID visitId) {
        return photos.existsByVisitIdAndUserIdAndProcessingStatusIn(
                visitId, userId, List.of(Photo.STATUS_PENDING, Photo.STATUS_PROCESSING));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, String> signPhotoPreviewUrls(UUID userId, Collection<UUID> photoIds) {
        if (photoIds == null || photoIds.isEmpty()) {
            return Map.of();
        }
        Set<UUID> uniqueIds = new HashSet<>(photoIds);
        List<Photo> owned = photos.findByUserIdAndIdIn(userId, uniqueIds);
        Map<UUID, String> result = new HashMap<>();
        for (Photo photo : owned) {
            // Prefer EXIF-stripped PREVIEW variant, fall back to EXIF-stripped THUMBNAIL; never expose original.
            String derivedUri = resolvePreviewOrThumbnailUri(photo);
            if (derivedUri != null) {
                String signed = storageAdapter.toPresignedGetUrl(derivedUri, s3Properties.getPresignedExpiryDuration());
                if (signed != null && !signed.isBlank() && !signed.startsWith("s3://")) {
                    result.put(photo.getId(), signed);
                }
            }
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, String> signPhotoThumbnailUrls(UUID userId, Collection<UUID> photoIds) {
        if (photoIds == null || photoIds.isEmpty()) {
            return Map.of();
        }
        Set<UUID> uniqueIds = new HashSet<>(photoIds);
        List<Photo> owned = photos.findByUserIdAndIdIn(userId, uniqueIds);
        Map<UUID, String> result = new HashMap<>();
        for (Photo photo : owned) {
            String derivedUri = (photo.getThumbnailAssetUrl() != null && !photo.getThumbnailAssetUrl().isBlank())
                    ? photo.getThumbnailAssetUrl()
                    : (photo.getPreviewAssetUrl() != null && !photo.getPreviewAssetUrl().isBlank()
                            ? photo.getPreviewAssetUrl()
                            : null);
            if (derivedUri != null) {
                String signed = storageAdapter.toPresignedGetUrl(derivedUri, s3Properties.getPresignedExpiryDuration());
                if (signed != null && !signed.isBlank() && !signed.startsWith("s3://")) {
                    result.put(photo.getId(), signed);
                }
            }
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AlbumPhotoRef> findOwnedAlbumPhotos(UUID userId, Collection<UUID> photoIds) {
        if (photoIds == null || photoIds.isEmpty()) {
            return List.of();
        }
        Set<UUID> uniqueIds = new HashSet<>(photoIds);
        return photos.findByUserIdAndIdIn(userId, uniqueIds).stream()
                .map(p -> new AlbumPhotoRef(
                        p.getId(),
                        p.getVisitId(),
                        p.getDestinationId(),
                        p.getCapturedAt(),
                        p.getLocationPrecision(),
                        p.getProcessingStatus(),
                        resolvePreviewOrThumbnailUri(p) != null))
                .toList();
    }

    @Override
    public Optional<byte[]> loadDerivedPhotoBytes(UUID userId, UUID photoId) {
        Optional<Photo> photoOpt = photos.findByIdAndUserId(photoId, userId);
        if (photoOpt.isEmpty()) {
            return Optional.empty();
        }
        // Strictly use EXIF-stripped derived variant (PREVIEW, fallback THUMBNAIL); never original_asset_url.
        String derivedUri = resolvePreviewOrThumbnailUri(photoOpt.get());
        if (derivedUri == null) {
            return Optional.empty();
        }
        Optional<String> objectKey = storageAdapter.extractObjectKey(derivedUri);
        if (objectKey.isEmpty()) {
            return Optional.empty();
        }
        return storageAdapter.getObjectBytes(objectKey.get(), mediaProperties.getMaxFileBytes());
    }

    @Override
    public String storeDerivedExport(String objectKey, byte[] data, String contentType) {
        storageAdapter.putObjectBytes(objectKey, data, contentType);
        return storageAdapter.getStorageUri(objectKey);
    }

    @Override
    public Optional<SignedExportDownload> signExportDownload(String storageUri) {
        if (storageUri == null || storageUri.isBlank()) {
            return Optional.empty();
        }
        Duration expiry = s3Properties.getPresignedExpiryDuration();
        String signed = storageAdapter.toPresignedGetUrl(storageUri, expiry);
        if (signed == null || signed.isBlank() || signed.startsWith("s3://")) {
            return Optional.empty();
        }
        return Optional.of(new SignedExportDownload(signed, Instant.now().plus(expiry)));
    }

    @Override
    public void deleteStoredObject(String storageUri) {
        storageAdapter.extractObjectKey(storageUri).ifPresent(key -> {
            try {
                storageAdapter.deleteObject(key);
            } catch (RuntimeException ex) {
                log.warn("Best-effort S3 delete failed for derived object: exception={}",
                        ex.getClass().getSimpleName());
            }
        });
    }

    @Override
    @Transactional(readOnly = true)
    public boolean allOwnedByUser(UUID userId, Collection<UUID> photoIds) {
        if (photoIds == null || photoIds.isEmpty()) {
            return true;
        }
        Set<UUID> uniqueIds = new HashSet<>(photoIds);
        return photos.findByUserIdAndIdIn(userId, uniqueIds).size() == uniqueIds.size();
    }

    @Override
    @Transactional(readOnly = true)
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
            if (resolvePreviewOrThumbnailUri(photo) == null) {
                return false;
            }
            if (requiredVisitId != null && !requiredVisitId.equals(photo.getVisitId())) {
                return false;
            }
        }
        return true;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ExportView> findPhotoExport(UUID userId, UUID exportId) {
        return photoExportService.findExport(userId, exportId);
    }

    private static String resolvePreviewOrThumbnailUri(Photo photo) {
        if (photo.getPreviewAssetUrl() != null && !photo.getPreviewAssetUrl().isBlank()) {
            return photo.getPreviewAssetUrl();
        }
        if (photo.getThumbnailAssetUrl() != null && !photo.getThumbnailAssetUrl().isBlank()) {
            return photo.getThumbnailAssetUrl();
        }
        return null;
    }
}
