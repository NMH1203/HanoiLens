package vn.edu.usth.hanoilens.modules.media.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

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

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "technique_tags", nullable = false, columnDefinition = "jsonb")
    private List<String> techniqueTags = new ArrayList<>();

    @Column(name = "sharpness_score")
    private Double sharpnessScore;

    @Column(name = "perceptual_hash", length = 16)
    private String perceptualHash;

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

    public List<String> getTechniqueTags() {
        return techniqueTags == null ? List.of() : List.copyOf(techniqueTags);
    }

    public Double getSharpnessScore() {
        return sharpnessScore;
    }

    public String getPerceptualHash() {
        return perceptualHash;
    }

    public void updateCaption(String caption) {
        this.caption = caption;
    }

    public void updateLandmarkId(UUID landmarkId) {
        this.landmarkId = landmarkId;
    }

    public void updateLocationPrecision(String locationPrecision) {
        if (locationPrecision == null || locationPrecision.isBlank()) {
            throw new IllegalArgumentException("locationPrecision must not be blank.");
        }
        this.locationPrecision = locationPrecision;
    }

    public void updateTechniqueTags(List<String> techniqueTags) {
        this.techniqueTags = techniqueTags == null ? new ArrayList<>() : new ArrayList<>(techniqueTags);
    }

    private static final int MAX_ERROR_CODE_LENGTH = 60;

    /**
     * Transitions this photo to {@code READY} with derived variant URLs and completion timestamp.
     * Satisfies {@code ck_photos_processing_ready} ({@code processed_at} and {@code thumbnail_asset_url} non-null).
     */
    public void markReady(String thumbnailAssetUrl, String previewAssetUrl, Instant processedAt) {
        if (thumbnailAssetUrl == null || thumbnailAssetUrl.isBlank()) {
            throw new IllegalArgumentException("thumbnailAssetUrl must not be blank.");
        }
        if (processedAt == null) {
            throw new IllegalArgumentException("processedAt must not be null.");
        }
        this.processingStatus = STATUS_READY;
        this.processingErrorCode = null;
        this.thumbnailAssetUrl = thumbnailAssetUrl;
        this.previewAssetUrl = previewAssetUrl;
        this.processedAt = processedAt;
    }

    /**
     * Transitions this photo to {@code FAILED} with a short machine-readable error code
     * (V6 {@code photos.processing_error_code}); never stores raw exception text.
     */
    public void markFailed(String errorCode) {
        markFailed(errorCode, null);
    }

    /**
     * Transitions this photo to {@code FAILED} with a truncated machine-readable error code
     * and optional failure timestamp.
     */
    public void markFailed(String errorCode, Instant processedAt) {
        if (errorCode == null || errorCode.isBlank()) {
            throw new IllegalArgumentException("errorCode must not be blank.");
        }
        String trimmed = errorCode.trim();
        this.processingStatus = STATUS_FAILED;
        this.processingErrorCode = trimmed.length() > MAX_ERROR_CODE_LENGTH
                ? trimmed.substring(0, MAX_ERROR_CODE_LENGTH)
                : trimmed;
        this.processedAt = processedAt;
    }
}
