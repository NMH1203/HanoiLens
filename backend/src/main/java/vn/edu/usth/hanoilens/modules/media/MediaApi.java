package vn.edu.usth.hanoilens.modules.media;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Published application-service interface of the media module for cross-module consumers such as
 * {@code recap} (Spring Modulith boundary).
 */
public interface MediaApi {

    record VisitPhotoRef(
            UUID id,
            Instant capturedAt,
            UUID landmarkId,
            Double sharpnessScore,
            String perceptualHash) {

        public VisitPhotoRef(UUID id, Instant capturedAt, UUID landmarkId) {
            this(id, capturedAt, landmarkId, null, null);
        }
    }

    /** Public export status view returned by {@code GET /v1/exports/{exportId}} (T40 / T49). */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    record ExportView(
            UUID id,
            String status,
            String statusUrl,
            String downloadUrl,
            Instant expiresAt
    ) {
    }

    /** Owned photo metadata required to validate, compose, and render albums (Task T49). */
    record AlbumPhotoRef(
            UUID id,
            UUID visitId,
            UUID destinationId,
            Instant capturedAt,
            String locationPrecision,
            String processingStatus,
            boolean hasDerivedAsset
    ) {
    }

    /** Short-lived presigned export download URL with its exact expiration instant (Task T49). */
    record SignedExportDownload(String downloadUrl, Instant expiresAt) {
    }

    /**
     * Returns READY photos owned by {@code userId} taken during {@code visitId}, ordered by
     * capture timestamp ascending ({@code capturedAt ASC, id ASC}).
     */
    List<VisitPhotoRef> findReadyVisitPhotos(UUID userId, UUID visitId);

    /**
     * Returns {@code true} if the visit still has any photos in {@code PENDING} or {@code PROCESSING}
     * state so recap generation can wait briefly before composing the album.
     */
    boolean hasInFlightVisitPhotos(UUID userId, UUID visitId);

    /**
     * Signs short-lived HTTP(S) GET URLs for the derived {@code PREVIEW} (fallback {@code THUMBNAIL})
     * variants of photos owned by {@code userId}. Never uses immutable EXIF-bearing original assets
     * and never returns raw {@code s3://} storage URIs.
     */
    Map<UUID, String> signPhotoPreviewUrls(UUID userId, Collection<UUID> photoIds);

    /**
     * Signs short-lived HTTP(S) GET URLs for the derived {@code THUMBNAIL} (fallback {@code PREVIEW})
     * variants of photos owned by {@code userId}. Never exposes raw {@code s3://} URIs or originals.
     */
    Map<UUID, String> signPhotoThumbnailUrls(UUID userId, Collection<UUID> photoIds);

    /**
     * Batch-loads owned photos for album validation, composition, and rendering (BOLA-scoped).
     * Missing IDs or IDs owned by other users are omitted.
     */
    List<AlbumPhotoRef> findOwnedAlbumPhotos(UUID userId, Collection<UUID> photoIds);

    /**
     * Loads bytes of the EXIF-stripped derived variant ({@code PREVIEW}, fallback {@code THUMBNAIL})
     * for a photo owned by {@code userId}. Never reads {@code original_asset_url}.
     */
    Optional<byte[]> loadDerivedPhotoBytes(UUID userId, UUID photoId);

    /**
     * Uploads derived export bytes (e.g. album ZIP or PDF) under {@code objectKey} and returns
     * its internal {@code s3://} storage URI (never exposed directly to API callers).
     */
    String storeDerivedExport(String objectKey, byte[] data, String contentType);

    /**
     * Converts an internal {@code s3://} export storage URI to a short-lived HTTP(S) presigned
     * GET download URL and expiration timestamp.
     */
    Optional<SignedExportDownload> signExportDownload(String storageUri);

    /** Best-effort deletion of a stored derived object given its internal {@code s3://} URI. */
    void deleteStoredObject(String storageUri);

    /**
     * Returns {@code true} iff every photo ID in {@code photoIds} exists and is owned by {@code userId}.
     */
    boolean allOwnedByUser(UUID userId, Collection<UUID> photoIds);

    /**
     * Returns {@code true} iff every photo ID in {@code photoIds} is owned by {@code userId}, has
     * {@code processing_status = READY} with a derived preview/thumbnail asset, and (when
     * {@code requiredVisitId} is non-null) belongs to {@code requiredVisitId}.
     */
    boolean allReadyForRecap(UUID userId, UUID requiredVisitId, Collection<UUID> photoIds);

    /**
     * Looks up a photo export owned by {@code userId}, signing a short-lived HTTP(S) GET download
     * URL and expiry timestamp only when {@code status == READY} (BOLA-scoped, Task T40).
     */
    Optional<ExportView> findPhotoExport(UUID userId, UUID exportId);
}
