package vn.edu.usth.hanoilens.modules.media.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoEditRequest;

/**
 * Non-destructive derived edit variant of a user's photo (table {@code photo_variants}, V22 / Task T48).
 */
@Entity
@Table(name = "photo_variants")
public class PhotoVariant {

    public static final String KIND_EDIT = "EDIT";

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";

    private static final int MAX_ERROR_CODE_LENGTH = 60;

    @Id
    private UUID id;

    @Column(name = "photo_id", nullable = false)
    private UUID photoId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "kind", nullable = false, length = 16)
    private String kind;

    @Column(name = "status", nullable = false, length = 16)
    private String status;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "asset_url")
    private String assetUrl;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "edit_recipe", nullable = false, columnDefinition = "jsonb")
    private PhotoEditRequest editRecipe;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "processing_token")
    private UUID processingToken;

    @Column(name = "processing_started_at")
    private Instant processingStartedAt;

    protected PhotoVariant() {
    }

    public PhotoVariant(
            UUID id,
            UUID photoId,
            UUID userId,
            String kind,
            String status,
            PhotoEditRequest editRecipe,
            Instant createdAt) {
        this.id = id;
        this.photoId = photoId;
        this.userId = userId;
        this.kind = kind;
        this.status = status;
        this.editRecipe = editRecipe;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getPhotoId() {
        return photoId;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getKind() {
        return kind;
    }

    public String getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getAssetUrl() {
        return assetUrl;
    }

    public PhotoEditRequest getEditRecipe() {
        return editRecipe;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public boolean isClaimedBy(UUID token) {
        return token != null && token.equals(processingToken) && STATUS_PROCESSING.equals(status);
    }

    public void markReady(String assetUrl, Instant processedAt) {
        if (assetUrl == null || assetUrl.isBlank()) {
            throw new IllegalArgumentException("assetUrl must not be blank for READY variant.");
        }
        if (processedAt == null) {
            throw new IllegalArgumentException("processedAt must not be null for READY variant.");
        }
        this.status = STATUS_READY;
        this.errorCode = null;
        this.assetUrl = assetUrl;
        this.processedAt = processedAt;
        this.processingToken = null;
        this.processingStartedAt = null;
    }

    public void markFailed(String errorCode, Instant processedAt) {
        String safe = (errorCode == null || errorCode.isBlank()) ? "EDIT_RENDER_FAILED" : errorCode.trim();
        this.status = STATUS_FAILED;
        this.errorCode = safe.length() > MAX_ERROR_CODE_LENGTH
                ? safe.substring(0, MAX_ERROR_CODE_LENGTH)
                : safe;
        this.processedAt = processedAt;
        this.processingToken = null;
        this.processingStartedAt = null;
    }
}
