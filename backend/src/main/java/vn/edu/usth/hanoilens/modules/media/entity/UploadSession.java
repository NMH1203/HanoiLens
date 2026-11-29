package vn.edu.usth.hanoilens.modules.media.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "upload_sessions")
public class UploadSession {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_EXPIRED = "EXPIRED";
    public static final String STATUS_FAILED = "FAILED";

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "visit_id", nullable = false)
    private UUID visitId;

    @Column(name = "object_key", nullable = false, unique = true)
    private String objectKey;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Column(name = "content_type", nullable = false, length = 32)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private Long sizeBytes;

    @Column(name = "sha256_base64", nullable = false, length = 44)
    private String sha256Base64;

    @Column(name = "captured_at", nullable = false)
    private Instant capturedAt;

    @Column(name = "location_precision", nullable = false, length = 16)
    private String locationPrecision;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "photo_id")
    private UUID photoId;

    protected UploadSession() {
    }

    public UploadSession(UUID id, UUID userId, UUID visitId, String objectKey, String fileName,
            String contentType, Long sizeBytes, String sha256Base64, Instant capturedAt,
            String locationPrecision, Instant expiresAt, Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.visitId = visitId;
        this.objectKey = objectKey;
        this.fileName = fileName;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.sha256Base64 = sha256Base64;
        this.capturedAt = capturedAt;
        this.locationPrecision = locationPrecision;
        this.status = STATUS_PENDING;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public void complete(UUID photoId, Instant completedAt) {
        this.status = STATUS_COMPLETED;
        this.photoId = photoId;
        this.completedAt = completedAt;
    }

    public void expire() {
        this.status = STATUS_EXPIRED;
    }

    public boolean isPending() {
        return STATUS_PENDING.equals(status);
    }

    public boolean isCompleted() {
        return STATUS_COMPLETED.equals(status);
    }

    public boolean isExpired() {
        return STATUS_EXPIRED.equals(status);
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

    public String getObjectKey() {
        return objectKey;
    }

    public String getFileName() {
        return fileName;
    }

    public String getContentType() {
        return contentType;
    }

    public Long getSizeBytes() {
        return sizeBytes;
    }

    public String getSha256Base64() {
        return sha256Base64;
    }

    public Instant getCapturedAt() {
        return capturedAt;
    }

    public String getLocationPrecision() {
        return locationPrecision;
    }

    public String getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public UUID getPhotoId() {
        return photoId;
    }
}
