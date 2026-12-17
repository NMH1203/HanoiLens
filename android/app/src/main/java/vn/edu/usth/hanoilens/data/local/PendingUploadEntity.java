package vn.edu.usth.hanoilens.data.local;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * Room entity representing an offline-queued or in-flight photo upload (UI_DESIGN §7.3 N3 / §7.6 F3 / T55).
 *
 * <p><b>Privacy &amp; Security Invariant (SECURITY.md)</b>: Raw GPS coordinates ({@code latitude},
 * {@code longitude}, device {@code Location}) are strictly forbidden and NEVER stored here. Only
 * the user's symbolic {@code locationPrecision} enum ({@code NONE | DESTINATION | DISTRICT | APPROXIMATE | EXACT})
 * is persisted.
 */
@Entity(tableName = "pending_uploads")
public class PendingUploadEntity {

    public static final String STATUS_QUEUED = "QUEUED";
    public static final String STATUS_UPLOADING = "UPLOADING";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";

    @PrimaryKey
    @NonNull
    private String localId;

    @NonNull
    private String localFilePath;

    @NonNull
    private String fileName;

    @NonNull
    private String visitId;

    @Nullable
    private String destinationId;

    @NonNull
    private String mimeType;

    private long sizeBytes;

    @NonNull
    private String sha256Base64;

    @NonNull
    private String capturedAtIso;

    @NonNull
    private String locationPrecision;

    @NonNull
    private String idempotencyKey;

    @Nullable
    private String remoteUploadId;

    @Nullable
    private String remotePhotoId;

    @NonNull
    private String status;

    @Nullable
    private String errorCode;

    private int retryCount;

    private long createdAtMs;

    private long updatedAtMs;

    public PendingUploadEntity(
            @NonNull String localId,
            @NonNull String localFilePath,
            @NonNull String fileName,
            @NonNull String visitId,
            @Nullable String destinationId,
            @NonNull String mimeType,
            long sizeBytes,
            @NonNull String sha256Base64,
            @NonNull String capturedAtIso,
            @NonNull String locationPrecision,
            @NonNull String idempotencyKey,
            @Nullable String remoteUploadId,
            @Nullable String remotePhotoId,
            @NonNull String status,
            @Nullable String errorCode,
            int retryCount,
            long createdAtMs,
            long updatedAtMs) {
        this.localId = localId;
        this.localFilePath = localFilePath;
        this.fileName = fileName;
        this.visitId = visitId;
        this.destinationId = destinationId;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.sha256Base64 = sha256Base64;
        this.capturedAtIso = capturedAtIso;
        this.locationPrecision = locationPrecision;
        this.idempotencyKey = idempotencyKey;
        this.remoteUploadId = remoteUploadId;
        this.remotePhotoId = remotePhotoId;
        this.status = status;
        this.errorCode = errorCode;
        this.retryCount = retryCount;
        this.createdAtMs = createdAtMs;
        this.updatedAtMs = updatedAtMs;
    }

    @NonNull
    public String getLocalId() {
        return localId;
    }

    public void setLocalId(@NonNull String localId) {
        this.localId = localId;
    }

    @NonNull
    public String getLocalFilePath() {
        return localFilePath;
    }

    public void setLocalFilePath(@NonNull String localFilePath) {
        this.localFilePath = localFilePath;
    }

    @NonNull
    public String getFileName() {
        return fileName;
    }

    public void setFileName(@NonNull String fileName) {
        this.fileName = fileName;
    }

    @NonNull
    public String getVisitId() {
        return visitId;
    }

    public void setVisitId(@NonNull String visitId) {
        this.visitId = visitId;
    }

    @Nullable
    public String getDestinationId() {
        return destinationId;
    }

    public void setDestinationId(@Nullable String destinationId) {
        this.destinationId = destinationId;
    }

    @NonNull
    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(@NonNull String mimeType) {
        this.mimeType = mimeType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }

    @NonNull
    public String getSha256Base64() {
        return sha256Base64;
    }

    public void setSha256Base64(@NonNull String sha256Base64) {
        this.sha256Base64 = sha256Base64;
    }

    @NonNull
    public String getCapturedAtIso() {
        return capturedAtIso;
    }

    public void setCapturedAtIso(@NonNull String capturedAtIso) {
        this.capturedAtIso = capturedAtIso;
    }

    @NonNull
    public String getLocationPrecision() {
        return locationPrecision;
    }

    public void setLocationPrecision(@NonNull String locationPrecision) {
        this.locationPrecision = locationPrecision;
    }

    @NonNull
    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(@NonNull String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    @Nullable
    public String getRemoteUploadId() {
        return remoteUploadId;
    }

    public void setRemoteUploadId(@Nullable String remoteUploadId) {
        this.remoteUploadId = remoteUploadId;
    }

    @Nullable
    public String getRemotePhotoId() {
        return remotePhotoId;
    }

    public void setRemotePhotoId(@Nullable String remotePhotoId) {
        this.remotePhotoId = remotePhotoId;
    }

    @NonNull
    public String getStatus() {
        return status;
    }

    public void setStatus(@NonNull String status) {
        this.status = status;
    }

    @Nullable
    public String getErrorCode() {
        return errorCode;
    }

    public void setErrorCode(@Nullable String errorCode) {
        this.errorCode = errorCode;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public void setRetryCount(int retryCount) {
        this.retryCount = retryCount;
    }

    public long getCreatedAtMs() {
        return createdAtMs;
    }

    public void setCreatedAtMs(long createdAtMs) {
        this.createdAtMs = createdAtMs;
    }

    public long getUpdatedAtMs() {
        return updatedAtMs;
    }

    public void setUpdatedAtMs(long updatedAtMs) {
        this.updatedAtMs = updatedAtMs;
    }
}
