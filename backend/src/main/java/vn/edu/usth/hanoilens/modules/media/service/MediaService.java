package vn.edu.usth.hanoilens.modules.media.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.GeoPosition;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.LandmarkRef;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.PlaceRef;
import vn.edu.usth.hanoilens.modules.media.PhotoUploaded;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.config.S3Properties;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CompleteUploadRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CreateUploadRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.GeoPointDto;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoResponse;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoVariantResponse;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.UpdatePhotoRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.UploadSessionResponse;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoExport;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoVariant;
import vn.edu.usth.hanoilens.modules.media.entity.UploadSession;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoExportRepository;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoVariantRepository;
import vn.edu.usth.hanoilens.modules.media.repository.UploadSessionRepository;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRef;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Cursors;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.LocationPrecision;
import vn.edu.usth.hanoilens.shared.PagedResponse;

@Service
@Transactional
public class MediaService {

    private final VisitApi visitApi;
    private final DestinationApi destinationApi;
    private final UploadSessionRepository uploadSessions;
    private final PhotoRepository photos;
    private final PhotoVariantRepository photoVariants;
    private final PhotoExportRepository photoExports;
    private final S3StorageAdapter storageAdapter;
    private final S3Properties properties;
    private final MediaProperties mediaProperties;
    private final PhotoLocationPolicy locationPolicy;
    private final ApplicationEventPublisher events;

    public MediaService(
            VisitApi visitApi,
            DestinationApi destinationApi,
            UploadSessionRepository uploadSessions,
            PhotoRepository photos,
            S3StorageAdapter storageAdapter,
            S3Properties properties,
            MediaProperties mediaProperties,
            PhotoLocationPolicy locationPolicy,
            ApplicationEventPublisher events) {
        this(visitApi, destinationApi, uploadSessions, photos, null, null, storageAdapter,
                properties, mediaProperties, locationPolicy, events);
    }

    @Autowired
    public MediaService(
            VisitApi visitApi,
            DestinationApi destinationApi,
            UploadSessionRepository uploadSessions,
            PhotoRepository photos,
            PhotoVariantRepository photoVariants,
            PhotoExportRepository photoExports,
            S3StorageAdapter storageAdapter,
            S3Properties properties,
            MediaProperties mediaProperties,
            PhotoLocationPolicy locationPolicy,
            ApplicationEventPublisher events) {
        this.visitApi = visitApi;
        this.destinationApi = destinationApi;
        this.uploadSessions = uploadSessions;
        this.photos = photos;
        this.photoVariants = photoVariants;
        this.photoExports = photoExports;
        this.storageAdapter = storageAdapter;
        this.properties = properties;
        this.mediaProperties = mediaProperties;
        this.locationPolicy = locationPolicy;
        this.events = events;
    }

    public UploadSessionResponse createUpload(UUID userId, CreateUploadRequest request) {
        VisitRef visit = visitApi.findOwnedVisit(userId, request.visitId())
                .orElseThrow(() -> ApiException.notFound("Visit not found."));

        if ("ENDED".equals(visit.status()) || "CANCELLED".equals(visit.status())) {
            throw ApiException.conflict("VISIT_ALREADY_CLOSED", "Cannot upload photos to a closed visit.");
        }

        if (request.sizeBytes() > mediaProperties.getMaxFileBytes()) {
            throw ImageValidationException.tooLarge("Declared file size exceeds the maximum allowed byte limit.");
        }

        String ext = "image/png".equalsIgnoreCase(request.contentType()) ? "png" : "jpg";
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String objectKey = String.format("photos/%s/%d/%02d/%s.%s",
                userId, today.getYear(), today.getMonthValue(), UUID.randomUUID(), ext);

        Instant now = Instant.now();
        Instant capturedAt = request.capturedAt() != null ? request.capturedAt() : now;
        if (capturedAt.isAfter(now.plus(java.time.Duration.ofMinutes(2)))) {
            throw ApiException.badRequest("INVALID_CAPTURED_AT", "capturedAt cannot be in the future.");
        }

        LocationPrecision visitPrecision = visit.locationPrecision() != null
                ? LocationPrecision.valueOf(visit.locationPrecision())
                : LocationPrecision.DESTINATION;
        LocationPrecision precision = request.locationPrecision() != null
                ? request.locationPrecision()
                : visitPrecision;
        if (locationPolicy.isMorePreciseThan(precision, visitPrecision)) {
            throw ApiException.unprocessable("PRECISION_ESCALATION",
                    "locationPrecision cannot exceed the visit's permitted location precision.");
        }

        validateSha256(request.sha256());

        Instant expiresAt = now.plus(properties.getPresignedExpiryDuration());

        String presignedUrl = storageAdapter.generatePresignedPutUrl(
                objectKey, request.contentType(), request.sha256(), properties.getPresignedExpiryDuration());

        UUID uploadId = Ids.newId();
        UploadSession session = new UploadSession(
                uploadId,
                userId,
                visit.id(),
                objectKey,
                request.fileName(),
                request.contentType(),
                request.sizeBytes(),
                request.sha256(),
                capturedAt,
                precision.name(),
                expiresAt,
                now
        );
        uploadSessions.save(session);

        Map<String, String> requiredHeaders = Map.of(
                "Content-Type", request.contentType(),
                "x-amz-checksum-sha256", request.sha256()
        );

        return new UploadSessionResponse(
                session.getId(),
                presignedUrl,
                "PUT",
                requiredHeaders,
                session.getExpiresAt()
        );
    }

    public PhotoResponse completeUpload(UUID userId, UUID uploadId, CompleteUploadRequest request) {
        UploadSession session = uploadSessions.findByIdAndUserId(uploadId, userId)
                .orElseThrow(() -> ApiException.notFound("Upload session not found."));

        // Idempotent: repeated completion returns original photo without rescheduling duplicate work
        if (session.isCompleted()) {
            if (session.getPhotoId() == null) {
                throw ApiException.conflict("INVALID_UPLOAD_STATE", "Upload session is marked completed without photo.");
            }
            Photo photo = photos.findByIdAndUserId(session.getPhotoId(), userId)
                    .orElseThrow(() -> ApiException.notFound("Photo not found."));
            return toResponse(photo);
        }

        if (!session.isPending()) {
            throw ApiException.conflict("INVALID_UPLOAD_STATE", "Upload session is " + session.getStatus());
        }

        if (Instant.now().isAfter(session.getExpiresAt())) {
            session.expire();
            uploadSessions.save(session);
            throw ApiException.badRequest("UPLOAD_EXPIRED", "Upload session has expired.");
        }

        // Verify the exact server-generated key and the metadata bound to this upload session.
        var uploadedObject = storageAdapter.headObject(session.getObjectKey());
        if (uploadedObject.isEmpty()) {
            throw ApiException.badRequest("OBJECT_NOT_FOUND",
                    "Uploaded object was not found in storage. Ensure PUT upload completed successfully.");
        }
        HeadObjectResponse metadata = uploadedObject.get();
        if (metadata.contentLength() != null && metadata.contentLength() > mediaProperties.getMaxFileBytes()) {
            throw ImageValidationException.tooLarge("Uploaded object exceeds the maximum allowed byte limit.");
        }
        if (!Objects.equals(metadata.contentLength(), session.getSizeBytes())
                || !session.getContentType().equalsIgnoreCase(metadata.contentType())
                || !session.getSha256Base64().equals(metadata.checksumSHA256())) {
            throw ApiException.badRequest("UPLOAD_METADATA_MISMATCH",
                    "Uploaded object does not match the declared size, content type, or SHA-256 checksum.");
        }

        VisitRef visit = visitApi.findOwnedVisit(userId, session.getVisitId())
                .orElseThrow(() -> ApiException.notFound("Visit not found."));

        LocationPrecision sessionPrecision = LocationPrecision.valueOf(session.getLocationPrecision());
        LocationPrecision visitPrecision = visit.locationPrecision() != null
                ? LocationPrecision.valueOf(visit.locationPrecision())
                : LocationPrecision.DESTINATION;
        String effectivePrecision = (locationPolicy.isMorePreciseThan(sessionPrecision, visitPrecision)
                ? visitPrecision
                : sessionPrecision).name();

        UUID photoId = Ids.newId();
        String originalAssetUrl = storageAdapter.getStorageUri(session.getObjectKey());
        Photo photo = new Photo(
                photoId,
                userId,
                session.getVisitId(),
                visit.destinationId(),
                null,
                originalAssetUrl,
                session.getCapturedAt(),
                effectivePrecision,
                Photo.STATUS_PROCESSING
        );
        photos.save(photo);

        session.complete(photoId, Instant.now());
        uploadSessions.save(session);

        events.publishEvent(new PhotoUploaded(
                photo.getId(),
                session.getId(),
                userId,
                session.getVisitId(),
                visit.destinationId(),
                session.getObjectKey(),
                session.getContentType(),
                session.getSizeBytes(),
                session.getCapturedAt(),
                effectivePrecision
        ));

        return toResponse(photo);
    }

    @Transactional(readOnly = true)
    public PhotoResponse getPhoto(UUID userId, UUID photoId) {
        Photo photo = photos.findByIdAndUserId(photoId, userId)
                .orElseThrow(() -> ApiException.notFound("Photo not found."));
        return toResponse(photo);
    }

    @Transactional(readOnly = true)
    public PagedResponse<PhotoResponse> listVisitPhotos(
            UUID userId, UUID visitId, String cursor, Integer requestedLimit) {
        visitApi.findOwnedVisit(userId, visitId)
                .orElseThrow(() -> ApiException.notFound("Visit not found."));

        int limit = Cursors.limit(requestedLimit);
        Cursors.Keyset keyset = Cursors.decodeKeyset(cursor);
        Pageable pageable = PageRequest.of(0, limit + 1);

        List<Photo> rows = keyset == null
                ? photos.findFirstPageByVisitIdAndUserId(visitId, userId, pageable)
                : photos.findPageAfterCursorByVisitIdAndUserId(visitId, userId, keyset.at(), keyset.id(), pageable);

        boolean hasMore = rows.size() > limit;
        List<Photo> pageItems = hasMore ? rows.subList(0, limit) : rows;
        String nextCursor = hasMore
                ? Cursors.encodeKeyset(
                        pageItems.get(pageItems.size() - 1).getCapturedAt(),
                        pageItems.get(pageItems.size() - 1).getId())
                : null;

        List<PhotoResponse> mapped = toResponses(pageItems);
        return PagedResponse.of(mapped, nextCursor);
    }

    public PhotoResponse updatePhoto(UUID userId, UUID photoId, UpdatePhotoRequest request) {
        Photo photo = photos.findByIdAndUserId(photoId, userId)
                .orElseThrow(() -> ApiException.notFound("Photo not found."));

        if (request == null || !request.hasAnyField()) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "At least one editable field must be provided.");
        }

        if (request.isLocationPrecisionProvided()) {
            LocationPrecision requested = request.getLocationPrecision();
            if (requested == null) {
                throw ApiException.invalidField("locationPrecision", "must not be null");
            }
            LocationPrecision current = LocationPrecision.valueOf(photo.getLocationPrecision());
            if (locationPolicy.isMorePreciseThan(requested, current)) {
                throw ApiException.unprocessable("PRECISION_ESCALATION",
                        "locationPrecision cannot exceed the photo's permitted location precision.");
            }
            visitApi.findOwnedVisit(userId, photo.getVisitId())
                    .map(VisitRef::locationPrecision)
                    .filter(Objects::nonNull)
                    .map(LocationPrecision::valueOf)
                    .ifPresent(visitPrecision -> {
                        if (locationPolicy.isMorePreciseThan(requested, visitPrecision)) {
                            throw ApiException.unprocessable("PRECISION_ESCALATION",
                                    "locationPrecision cannot exceed the visit's permitted location precision.");
                        }
                    });
            photo.updateLocationPrecision(requested.name());
        }

        if (request.isLandmarkIdProvided()) {
            UUID requestedLandmarkId = request.getLandmarkId();
            if (requestedLandmarkId == null) {
                photo.updateLandmarkId(null);
            } else {
                LandmarkRef landmark = destinationApi.findLandmark(requestedLandmarkId)
                        .orElseThrow(() -> ApiException.invalidField("landmarkId", "Landmark does not exist."));
                if (!landmark.destinationId().equals(photo.getDestinationId())) {
                    throw ApiException.invalidField("landmarkId",
                            "Landmark does not belong to this photo's destination.");
                }
                photo.updateLandmarkId(landmark.id());
            }
        }

        if (request.isCaptionProvided()) {
            String caption = request.getCaption();
            photo.updateCaption(caption == null ? null : caption.trim());
        }

        if (request.isTechniqueTagsProvided()) {
            List<String> rawTags = request.getTechniqueTags();
            if (rawTags == null) {
                throw ApiException.invalidField("techniqueTags", "must not be null");
            }
            Set<String> normalized = new LinkedHashSet<>();
            for (String tag : rawTags) {
                if (tag != null && !tag.isBlank()) {
                    normalized.add(tag.trim());
                }
            }
            photo.updateTechniqueTags(new ArrayList<>(normalized));
        }

        photos.save(photo);
        return toResponse(photo);
    }

    public void deletePhoto(UUID userId, UUID photoId) {
        Photo photo = photos.findByIdAndUserIdForUpdate(photoId, userId)
                .orElseThrow(() -> ApiException.notFound("Photo not found."));

        List<String> urisToDelete = new ArrayList<>();
        addIfPresent(urisToDelete, photo.getOriginalAssetUrl());
        addIfPresent(urisToDelete, photo.getThumbnailAssetUrl());
        addIfPresent(urisToDelete, photo.getPreviewAssetUrl());
        if (photoVariants != null) {
            for (PhotoVariant variant : photoVariants.findByPhotoIdAndUserIdOrderByCreatedAtAscIdAsc(photoId, userId)) {
                addIfPresent(urisToDelete, variant.getAssetUrl());
            }
        }
        if (photoExports != null) {
            for (PhotoExport export : photoExports.findByPhotoIdAndUserIdForUpdate(photoId, userId)) {
                addIfPresent(urisToDelete, export.getExportedAssetUrl());
            }
        }

        photos.delete(photo);
        events.publishEvent(new PhotoDeleted(photoId, List.copyOf(urisToDelete)));
    }

    private PhotoResponse toResponse(Photo photo) {
        return toResponses(List.of(photo)).get(0);
    }

    private List<PhotoResponse> toResponses(List<Photo> photoList) {
        if (photoList.isEmpty()) {
            return List.of();
        }

        Set<UUID> destinationIdsNeedingCoords = photoList.stream()
                .filter(p -> needsCoordinates(LocationPrecision.valueOf(p.getLocationPrecision())))
                .map(Photo::getDestinationId)
                .collect(Collectors.toSet());

        Set<UUID> landmarkIdsNeedingCoords = photoList.stream()
                .filter(p -> LocationPrecision.EXACT.name().equals(p.getLocationPrecision()))
                .map(Photo::getLandmarkId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<UUID, PlaceRef> placesById = destinationIdsNeedingCoords.isEmpty()
                ? Map.of()
                : destinationApi.findPublishedPlaces(destinationIdsNeedingCoords).stream()
                        .collect(Collectors.toMap(PlaceRef::id, Function.identity(), (a, b) -> a));

        Map<UUID, GeoPosition> landmarksById = landmarkIdsNeedingCoords.isEmpty()
                ? Map.of()
                : destinationApi.findLandmarkPositions(landmarkIdsNeedingCoords);

        Map<UUID, List<PhotoVariant>> editVariantsByPhotoId = Map.of();
        if (photoVariants != null) {
            UUID ownerId = photoList.get(0).getUserId();
            List<UUID> photoIds = photoList.stream().map(Photo::getId).toList();
            editVariantsByPhotoId = photoVariants
                    .findByPhotoIdInAndUserIdOrderByCreatedAtAscIdAsc(photoIds, ownerId)
                    .stream()
                    .collect(Collectors.groupingBy(PhotoVariant::getPhotoId));
        }

        Map<UUID, List<PhotoVariant>> finalEditVariants = editVariantsByPhotoId;
        return photoList.stream()
                .map(photo -> buildPhotoResponse(
                        photo, placesById, landmarksById, finalEditVariants.getOrDefault(photo.getId(), List.of())))
                .toList();
    }

    private PhotoResponse buildPhotoResponse(
            Photo photo,
            Map<UUID, PlaceRef> placesById,
            Map<UUID, GeoPosition> landmarksById,
            List<PhotoVariant> editVariants) {
        LocationPrecision precision = LocationPrecision.valueOf(photo.getLocationPrecision());
        GeoPointDto location = locationPolicy.projectLocation(
                precision,
                placesById.get(photo.getDestinationId()),
                photo.getLandmarkId() == null ? null : landmarksById.get(photo.getLandmarkId())
        );

        String signedThumbUrl = signAssetUrl(photo.getThumbnailAssetUrl());
        String signedPreviewUrl = signAssetUrl(photo.getPreviewAssetUrl());

        List<PhotoVariantResponse> variants = new ArrayList<>();
        variants.add(new PhotoVariantResponse(
                variantId(photo.getId(), "THUMBNAIL"),
                "THUMBNAIL",
                signedThumbUrl != null ? Photo.STATUS_READY : photo.getProcessingStatus(),
                signedThumbUrl));
        variants.add(new PhotoVariantResponse(
                variantId(photo.getId(), "PREVIEW"),
                "PREVIEW",
                signedPreviewUrl != null ? Photo.STATUS_READY : photo.getProcessingStatus(),
                signedPreviewUrl));
        for (PhotoVariant edit : editVariants) {
            variants.add(new PhotoVariantResponse(
                    edit.getId(),
                    edit.getKind(),
                    edit.getStatus(),
                    signAssetUrl(edit.getAssetUrl())));
        }

        return new PhotoResponse(
                photo.getId(),
                photo.getVisitId(),
                photo.getDestinationId(),
                photo.getLandmarkId(),
                photo.getProcessingStatus(),
                photo.getProcessingErrorCode(),
                photo.getCaption(),
                photo.getCapturedAt(),
                precision,
                location,
                photo.getTechniqueTags(),
                variants,
                photo.getProcessedAt(),
                signedThumbUrl,
                signedPreviewUrl
        );
    }

    private String signAssetUrl(String storageUri) {
        if (storageUri == null || storageUri.isBlank()) {
            return null;
        }
        return storageAdapter.toPresignedGetUrl(storageUri, properties.getPresignedExpiryDuration());
    }

    private static boolean needsCoordinates(LocationPrecision precision) {
        return precision == LocationPrecision.APPROXIMATE || precision == LocationPrecision.EXACT;
    }

    private static UUID variantId(UUID photoId, String kind) {
        return UUID.nameUUIDFromBytes((photoId + ":" + kind).getBytes(StandardCharsets.UTF_8));
    }

    private static void addIfPresent(List<String> target, String value) {
        if (value != null && !value.isBlank()) {
            target.add(value);
        }
    }

    private static void validateSha256(String sha256Base64) {
        try {
            if (Base64.getDecoder().decode(sha256Base64).length != 32) {
                throw new IllegalArgumentException("SHA-256 must decode to 32 bytes.");
            }
        } catch (IllegalArgumentException exception) {
            throw ApiException.badRequest("INVALID_SHA256", "sha256 must be a Base64-encoded SHA-256 digest.");
        }
    }
}
