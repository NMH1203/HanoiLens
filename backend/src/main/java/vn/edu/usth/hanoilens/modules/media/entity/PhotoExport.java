package vn.edu.usth.hanoilens.modules.media.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Watermarked photo export job and derived asset record (tables V4, V6, V26 / Task T40).
 */
@Entity
@Table(name = "photo_exports")
public class PhotoExport {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";

    public static final String FORMAT_JPEG = "JPEG";

    public static final Set<String> ALLOWED_STYLES = Set.of(
            "POSTCARD",
            "MINIMALIST",
            "FILM_BORDER",
            "HERITAGE_MONOGRAM",
            "MAP_STAMP",
            "WEATHER",
            "VINTAGE",
            "MODERN",
            "MINIMAL",
            "HERITAGE"
    );

    public static final Set<String> ALLOWED_FIELDS = Set.of(
            "DESTINATION",
            "DISTRICT",
            "CAPTURED_AT",
            "WEATHER"
    );

    private static final int MAX_ERROR_CODE_LENGTH = 60;
    private static final int MAX_LOCATION_DISPLAY_LENGTH = 120;

    @Id
    private UUID id;

    @Column(name = "photo_id", nullable = false)
    private UUID photoId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "source_variant_id")
    private UUID sourceVariantId;

    @Column(name = "exported_asset_url")
    private String exportedAssetUrl;

    @Column(name = "stamp_style", nullable = false, length = 32)
    private String stampStyle;

    @Column(name = "weather_text", length = 80)
    private String weatherText;

    @Column(name = "custom_label", length = 120)
    private String customLabel;

    @Column(name = "location_display", nullable = false, length = 120)
    private String locationDisplay;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "fields", nullable = false, columnDefinition = "jsonb")
    private List<String> fields = new ArrayList<>();

    @Column(name = "location_precision", nullable = false, length = 16)
    private String locationPrecision;

    @Column(name = "format", nullable = false, length = 16)
    private String format;

    @Column(name = "quality", nullable = false)
    private int quality;

    @Column(name = "status", nullable = false, length = 16)
    private String status;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "exported_at")
    private Instant exportedAt;

    @Column(name = "processing_token")
    private UUID processingToken;

    @Column(name = "processing_started_at")
    private Instant processingStartedAt;

    protected PhotoExport() {
    }

    public PhotoExport(
            UUID id,
            UUID photoId,
            UUID userId,
            UUID sourceVariantId,
            String stampStyle,
            List<String> fields,
            String locationPrecision,
            String locationDisplay,
            String weatherText,
            String format,
            int quality,
            Instant requestedAt) {
        this.id = id;
        this.photoId = photoId;
        this.userId = userId;
        this.sourceVariantId = sourceVariantId;
        this.stampStyle = stampStyle;
        this.fields = fields == null ? new ArrayList<>() : new ArrayList<>(fields);
        this.locationPrecision = locationPrecision;
        this.locationDisplay = truncate(locationDisplay == null ? "" : locationDisplay, MAX_LOCATION_DISPLAY_LENGTH);
        this.weatherText = weatherText;
        this.format = format;
        this.quality = quality;
        this.status = STATUS_PENDING;
        this.requestedAt = requestedAt;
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

    public UUID getSourceVariantId() {
        return sourceVariantId;
    }

    public String getExportedAssetUrl() {
        return exportedAssetUrl;
    }

    public String getStampStyle() {
        return stampStyle;
    }

    public String getWeatherText() {
        return weatherText;
    }

    public String getCustomLabel() {
        return customLabel;
    }

    public String getLocationDisplay() {
        return locationDisplay;
    }

    public List<String> getFields() {
        return fields == null ? List.of() : List.copyOf(fields);
    }

    public String getLocationPrecision() {
        return locationPrecision;
    }

    public String getFormat() {
        return format;
    }

    public int getQuality() {
        return quality;
    }

    public String getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }

    public Instant getExportedAt() {
        return exportedAt;
    }

    public boolean isClaimedBy(UUID token) {
        return token != null && token.equals(processingToken) && STATUS_PROCESSING.equals(status);
    }

    public void markReady(String exportedAssetUrl, Instant exportedAt) {
        if (exportedAssetUrl == null || exportedAssetUrl.isBlank()) {
            throw new IllegalArgumentException("exportedAssetUrl must not be blank for READY export.");
        }
        if (exportedAt == null) {
            throw new IllegalArgumentException("exportedAt must not be null for READY export.");
        }
        this.status = STATUS_READY;
        this.errorCode = null;
        this.exportedAssetUrl = exportedAssetUrl;
        this.exportedAt = exportedAt;
        this.processingToken = null;
        this.processingStartedAt = null;
    }

    public void markFailed(String errorCode) {
        String safe = (errorCode == null || errorCode.isBlank()) ? "EXPORT_RENDER_FAILED" : errorCode.trim();
        this.status = STATUS_FAILED;
        this.errorCode = truncate(safe, MAX_ERROR_CODE_LENGTH);
        this.processingToken = null;
        this.processingStartedAt = null;
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
