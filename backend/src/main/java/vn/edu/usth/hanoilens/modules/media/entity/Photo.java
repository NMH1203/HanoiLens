package vn.edu.usth.hanoilens.modules.media.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "photos")
public class Photo {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "visit_id", nullable = false)
    private UUID visitId;

    @Column(name = "destination_id", nullable = false)
    private UUID destinationId;

    @Column(name = "landmark_id")
    private UUID landmarkId;

    @Column(name = "original_asset_url", nullable = false)
    private String originalAssetUrl;

    @Column(name = "captured_at", nullable = false)
    private Instant capturedAt;

    @Column(name = "location_precision", nullable = false, length = 16)
    private String locationPrecision;

    @Column(name = "processing_status", nullable = false, length = 16)
    private String processingStatus;

    @Column(name = "processing_error_code", length = 60)
    private String processingErrorCode;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "caption", length = 500)
    private String caption;

    @Column(name = "thumbnail_asset_url")
    private String thumbnailAssetUrl;

    @Column(name = "preview_asset_url")
    private String previewAssetUrl;

    protected Photo() {
    }

    public Photo(UUID id, UUID userId, UUID visitId, UUID destinationId, UUID landmarkId,
            String originalAssetUrl, Instant capturedAt, String locationPrecision, String processingStatus) {
        this.id = id;
        this.userId = userId;
        this.visitId = visitId;
        this.destinationId = destinationId;
        this.landmarkId = landmarkId;
        this.originalAssetUrl = originalAssetUrl;
        this.capturedAt = capturedAt;
        this.locationPrecision = locationPrecision;
        this.processingStatus = processingStatus;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getVisitId() {
        return visitId;
    }

    public UUID getDestinationId() {
        return destinationId;
    }

    public UUID getLandmarkId() {
        return landmarkId;
    }

    public String getOriginalAssetUrl() {
        return originalAssetUrl;
    }

    public Instant getCapturedAt() {
        return capturedAt;
    }

    public String getLocationPrecision() {
        return locationPrecision;
    }

    public String getProcessingStatus() {
        return processingStatus;
    }

    public String getProcessingErrorCode() {
        return processingErrorCode;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public String getCaption() {
        return caption;
    }

    public String getThumbnailAssetUrl() {
        return thumbnailAssetUrl;
    }

    public String getPreviewAssetUrl() {
        return previewAssetUrl;
    }

    /**
     * Transitions this photo to {@code FAILED} with a short machine-readable error code
     * (V6 {@code photos.processing_error_code}); never stores raw exception text.
     */
    public void markFailed(String errorCode) {
        if (errorCode == null || errorCode.isBlank()) {
            throw new IllegalArgumentException("errorCode must not be blank.");
        }
        this.processingStatus = STATUS_FAILED;
        this.processingErrorCode = errorCode;
    }
}
