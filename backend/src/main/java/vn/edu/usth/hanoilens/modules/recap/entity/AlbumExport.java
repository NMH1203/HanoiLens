package vn.edu.usth.hanoilens.modules.recap.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Asynchronous album export record supporting both {@code JOURNEY} albums ({@code album_id}) and
 * {@code DESTINATION} auto-recap albums ({@code recap_id}) in {@code JPEG_ZIP} or {@code PDF}
 * formats (Task T49).
 */
@Entity
@Table(name = "album_exports")
public class AlbumExport {

    public static final String FORMAT_JPEG_ZIP = "JPEG_ZIP";
    public static final String FORMAT_PDF = "PDF";

    public static final Set<String> ALLOWED_FORMATS = Set.of(FORMAT_JPEG_ZIP, FORMAT_PDF);

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";

    @Id
    private UUID id;

    @Column(name = "album_id")
    private UUID albumId;

    @Column(name = "recap_id")
    private UUID recapId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "format", nullable = false, length = 16)
    private String format;

    @Column(name = "status", nullable = false, length = 16)
    private String status;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "exported_asset_url", columnDefinition = "TEXT")
    private String exportedAssetUrl;

    @Column(name = "processing_token")
    private UUID processingToken;

    @Column(name = "processing_started_at")
    private Instant processingStartedAt;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "exported_at")
    private Instant exportedAt;

    protected AlbumExport() {
    }

    public static AlbumExport forJourneyAlbum(UUID id, UUID albumId, UUID userId, String format, Instant requestedAt) {
        return new AlbumExport(id, albumId, null, userId, format, requestedAt);
    }

    public static AlbumExport forDestinationRecap(UUID id, UUID recapId, UUID userId, String format, Instant requestedAt) {
        return new AlbumExport(id, null, recapId, userId, format, requestedAt);
    }

    private AlbumExport(UUID id, UUID albumId, UUID recapId, UUID userId, String format, Instant requestedAt) {
        this.id = id;
        this.albumId = albumId;
        this.recapId = recapId;
        this.userId = userId;
        this.format = format;
        this.status = STATUS_PENDING;
        this.requestedAt = requestedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAlbumId() {
        return albumId;
    }

    public UUID getRecapId() {
        return recapId;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getFormat() {
        return format;
    }

    public String getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getExportedAssetUrl() {
        return exportedAssetUrl;
    }

    public UUID getProcessingToken() {
        return processingToken;
    }

    public Instant getProcessingStartedAt() {
        return processingStartedAt;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }

    public Instant getExportedAt() {
        return exportedAt;
    }

    public void markReady(String assetUrl, Instant now) {
        this.status = STATUS_READY;
        this.errorCode = null;
        this.exportedAssetUrl = assetUrl;
        this.processingToken = null;
        this.processingStartedAt = null;
        this.exportedAt = now;
    }

    public void markFailed(String errorCode, Instant now) {
        this.status = STATUS_FAILED;
        this.errorCode = truncateErrorCode(errorCode);
        this.exportedAssetUrl = null;
        this.processingToken = null;
        this.processingStartedAt = null;
        this.exportedAt = now;
    }

    private static String truncateErrorCode(String code) {
        if (code == null || code.isBlank()) {
            return "ALBUM_EXPORT_FAILED";
        }
        String trimmed = code.trim();
        return trimmed.length() > 60 ? trimmed.substring(0, 60) : trimmed;
    }
}
