package vn.edu.usth.hanoilens.modules.media.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.GeoPosition;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.PlaceRef;
import vn.edu.usth.hanoilens.modules.media.MediaApi.ExportView;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.S3Properties;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.ExportResponse;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoExportRequest;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoExport;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoVariant;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoExportRepository;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoVariantRepository;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRef;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.LocationPrecision;

/**
 * Validates photo export requests (BOLA ownership, source variant readiness, anti-precision-escalation),
 * persists {@code PENDING} {@link PhotoExport} records, dispatches async Journey Stamp rendering,
 * and serves BOLA-scoped export status with short-lived presigned GET URLs (Task T40).
 */
@Service
@Transactional
public class PhotoExportService {

    private static final String DEFAULT_WEATHER_TEXT = "Hà Nội";

    private final PhotoRepository photos;
    private final PhotoVariantRepository photoVariants;
    private final PhotoExportRepository photoExports;
    private final DestinationApi destinationApi;
    private final VisitApi visitApi;
    private final PhotoLocationPolicy locationPolicy;
    private final S3StorageAdapter storageAdapter;
    private final S3Properties s3Properties;
    private final ApplicationEventPublisher events;

    public PhotoExportService(
            PhotoRepository photos,
            PhotoVariantRepository photoVariants,
            PhotoExportRepository photoExports,
            DestinationApi destinationApi,
            VisitApi visitApi,
            PhotoLocationPolicy locationPolicy,
            S3StorageAdapter storageAdapter,
            S3Properties s3Properties,
            ApplicationEventPublisher events) {
        this.photos = photos;
        this.photoVariants = photoVariants;
        this.photoExports = photoExports;
        this.destinationApi = destinationApi;
        this.visitApi = visitApi;
        this.locationPolicy = locationPolicy;
        this.storageAdapter = storageAdapter;
        this.s3Properties = s3Properties;
        this.events = events;
    }

    public ExportResponse createPhotoExport(UUID userId, UUID photoId, PhotoExportRequest request) {
        // 1. Photo ownership (BOLA -> 404) & readiness check (409)
        Photo photo = photos.findByIdAndUserId(photoId, userId)
                .orElseThrow(() -> ApiException.notFound("Photo not found."));

        if (!Photo.STATUS_READY.equals(photo.getProcessingStatus())) {
            throw ApiException.conflict("INVALID_PHOTO_STATE",
                    "Exports can only be created from a READY source photo.");
        }

        // 2. Optional sourceVariantId ownership (must belong to caller AND this photo -> 404) & READY check (409)
        String sourceAssetUrl = photo.getOriginalAssetUrl();
        UUID sourceVariantId = request.sourceVariantId();
        if (sourceVariantId != null) {
            PhotoVariant variant = photoVariants.findByIdAndUserId(sourceVariantId, userId)
                    .filter(v -> photoId.equals(v.getPhotoId()))
                    .orElseThrow(() -> ApiException.notFound("Source variant not found."));
            if (!PhotoVariant.STATUS_READY.equals(variant.getStatus())
                    || variant.getAssetUrl() == null
                    || variant.getAssetUrl().isBlank()) {
                throw ApiException.conflict("INVALID_VARIANT_STATE",
                        "Source edit variant must be READY before exporting.");
            }
            sourceAssetUrl = variant.getAssetUrl();
        }

        // 3. Validate style and requested stamp fields
        String normalizedStyle = request.style().trim().toUpperCase(java.util.Locale.ROOT);
        if (!PhotoExport.ALLOWED_STYLES.contains(normalizedStyle)) {
            throw ApiException.invalidField("style", "Unsupported journey stamp style.");
        }

        Set<String> normalizedFields = new LinkedHashSet<>();
        for (String rawField : request.effectiveFields()) {
            String field = rawField.trim().toUpperCase(java.util.Locale.ROOT);
            if (!PhotoExport.ALLOWED_FIELDS.contains(field)) {
                throw ApiException.invalidField("fields", "Unsupported field: " + rawField);
            }
            normalizedFields.add(field);
        }

        // 4. Strict server-side LocationPrecision anti-escalation guard (SECURITY.md TM-4.3)
        LocationPrecision requestedPrecision = request.locationPrecision();
        LocationPrecision photoPrecision = LocationPrecision.valueOf(photo.getLocationPrecision());
        if (locationPolicy.isMorePreciseThan(requestedPrecision, photoPrecision)) {
            throw ApiException.unprocessable("PRECISION_ESCALATION",
                    "Export locationPrecision cannot exceed the photo's permitted location precision.");
        }
        visitApi.findOwnedVisit(userId, photo.getVisitId())
                .map(VisitRef::locationPrecision)
                .filter(Objects::nonNull)
                .map(LocationPrecision::valueOf)
                .ifPresent(visitPrecision -> {
                    if (locationPolicy.isMorePreciseThan(requestedPrecision, visitPrecision)) {
                        throw ApiException.unprocessable("PRECISION_ESCALATION",
                                "Export locationPrecision cannot exceed the visit's permitted location precision.");
                    }
                });

        // 5. Derive privacy-safe location_display strictly from public destination/landmark metadata (never EXIF)
        String locationDisplay = resolveLocationDisplay(photo, requestedPrecision, normalizedFields);
        // Never print city label ("Hà Nội") when locationPrecision is NONE.
        String weatherText = (normalizedFields.contains("WEATHER") && requestedPrecision != LocationPrecision.NONE)
                ? DEFAULT_WEATHER_TEXT
                : null;

        UUID exportId = Ids.newId();
        List<String> fieldList = new ArrayList<>(normalizedFields);
        int quality = request.effectiveQuality();
        PhotoExport export = new PhotoExport(
                exportId,
                photo.getId(),
                userId,
                sourceVariantId,
                normalizedStyle,
                fieldList,
                requestedPrecision.name(),
                locationDisplay,
                weatherText,
                PhotoExport.FORMAT_JPEG,
                quality,
                Instant.now());
        photoExports.save(export);

        events.publishEvent(new PhotoExportRequested(
                export.getId(),
                photo.getId(),
                userId,
                sourceAssetUrl,
                normalizedStyle,
                fieldList,
                export.getLocationDisplay(),
                photo.getCapturedAt(),
                weatherText,
                quality));

        return new ExportResponse(
                export.getId(),
                export.getStatus(),
                statusUrl(export.getId()),
                null,
                null);
    }

    @Transactional(readOnly = true)
    public Optional<ExportView> findExport(UUID userId, UUID exportId) {
        return photoExports.findByIdAndUserId(exportId, userId)
                .map(this::toExportView);
    }

    private ExportView toExportView(PhotoExport export) {
        String downloadUrl = null;
        Instant expiresAt = null;
        if (PhotoExport.STATUS_READY.equals(export.getStatus())
                && export.getExportedAssetUrl() != null
                && !export.getExportedAssetUrl().isBlank()) {
            Duration expiry = s3Properties.getPresignedExpiryDuration();
            String signed = storageAdapter.toPresignedGetUrl(export.getExportedAssetUrl(), expiry);
            if (signed != null && !signed.isBlank() && !signed.startsWith("s3://")) {
                downloadUrl = signed;
                expiresAt = Instant.now().plus(expiry);
            }
        }
        return new ExportView(
                export.getId(),
                export.getStatus(),
                statusUrl(export.getId()),
                downloadUrl,
                expiresAt);
    }

    private String resolveLocationDisplay(
            Photo photo, LocationPrecision requestedPrecision, Set<String> fields) {
        if (requestedPrecision == LocationPrecision.NONE
                || (!fields.contains("DESTINATION") && !fields.contains("DISTRICT"))) {
            return "";
        }
        PlaceRef destination = destinationApi.findPublishedPlaces(List.of(photo.getDestinationId())).stream()
                .findFirst()
                .orElse(null);
        GeoPosition landmarkPos = null;
        if (requestedPrecision == LocationPrecision.EXACT && photo.getLandmarkId() != null) {
            Map<UUID, GeoPosition> positions = destinationApi.findLandmarkPositions(List.of(photo.getLandmarkId()));
            landmarkPos = positions.get(photo.getLandmarkId());
        }
        return locationPolicy.formatLocationDisplay(requestedPrecision, fields, destination, landmarkPos);
    }

    static String statusUrl(UUID exportId) {
        return "/v1/exports/" + exportId;
    }
}
