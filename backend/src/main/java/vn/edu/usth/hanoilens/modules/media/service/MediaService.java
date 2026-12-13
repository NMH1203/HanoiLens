package vn.edu.usth.hanoilens.modules.media.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import vn.edu.usth.hanoilens.modules.media.PhotoUploaded;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.config.S3Properties;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CompleteUploadRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CreateUploadRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoResponse;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.UploadSessionResponse;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.entity.UploadSession;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;
import vn.edu.usth.hanoilens.modules.media.repository.UploadSessionRepository;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRef;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.LocationPrecision;

@Service
@Transactional
public class MediaService {

    private final VisitApi visitApi;
    private final UploadSessionRepository uploadSessions;
    private final PhotoRepository photos;
    private final S3StorageAdapter storageAdapter;
    private final S3Properties properties;
    private final MediaProperties mediaProperties;
    private final ApplicationEventPublisher events;

    public MediaService(VisitApi visitApi, UploadSessionRepository uploadSessions,
            PhotoRepository photos, S3StorageAdapter storageAdapter,
            S3Properties properties, MediaProperties mediaProperties, ApplicationEventPublisher events) {
        this.visitApi = visitApi;
        this.uploadSessions = uploadSessions;
        this.photos = photos;
        this.storageAdapter = storageAdapter;
        this.properties = properties;
        this.mediaProperties = mediaProperties;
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

        LocationPrecision precision = request.locationPrecision() != null
                ? request.locationPrecision()
                : (visit.locationPrecision() != null
                        ? LocationPrecision.valueOf(visit.locationPrecision())
                        : LocationPrecision.DESTINATION);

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
                session.getLocationPrecision(),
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
                session.getLocationPrecision()
        ));

        return toResponse(photo);
    }

    @Transactional(readOnly = true)
    public PhotoResponse getPhoto(UUID userId, UUID photoId) {
        Photo photo = photos.findByIdAndUserId(photoId, userId)
                .orElseThrow(() -> ApiException.notFound("Photo not found."));
        return toResponse(photo);
    }

    private PhotoResponse toResponse(Photo photo) {
        return new PhotoResponse(
                photo.getId(),
                photo.getVisitId(),
                photo.getDestinationId(),
                photo.getLandmarkId(),
                photo.getProcessingStatus(),
                photo.getProcessingErrorCode(),
                photo.getCaption(),
                photo.getCapturedAt(),
                LocationPrecision.valueOf(photo.getLocationPrecision()),
                photo.getProcessedAt(),
                signAssetUrl(photo.getThumbnailAssetUrl()),
                signAssetUrl(photo.getPreviewAssetUrl())
        );
    }

    private String signAssetUrl(String storageUri) {
        if (storageUri == null || storageUri.isBlank()) {
            return null;
        }
        return storageAdapter.toPresignedGetUrl(storageUri, properties.getPresignedExpiryDuration());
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
