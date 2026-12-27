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
