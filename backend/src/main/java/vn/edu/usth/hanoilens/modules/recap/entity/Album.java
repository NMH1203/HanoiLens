package vn.edu.usth.hanoilens.modules.recap.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * User-composed {@code JOURNEY} album aggregating photos from 1–10 owned visits (Task T49).
 */
@Entity
@Table(name = "albums")
public class Album {

    public static final String KIND_JOURNEY = "JOURNEY";
    public static final String KIND_DESTINATION = "DESTINATION";

    public static final String LAYOUT_TIMELINE = "TIMELINE";
    public static final String LAYOUT_BY_DESTINATION = "BY_DESTINATION";
    public static final String LAYOUT_POSTCARD = "POSTCARD";
    public static final String LAYOUT_FILM = "FILM";

    public static final Set<String> ALLOWED_LAYOUTS = Set.of(
            LAYOUT_TIMELINE, LAYOUT_BY_DESTINATION, LAYOUT_POSTCARD, LAYOUT_FILM
    );

    public static final Set<String> ALLOWED_PRECISIONS = Set.of(
            "NONE", "DISTRICT", "DESTINATION"
    );

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "kind", nullable = false, length = 16)
    private String kind;

    @Column(name = "title", nullable = false, length = 120)
    private String title;

    @Column(name = "layout", nullable = false, length = 24)
    private String layout;

    @Column(name = "location_precision", nullable = false, length = 16)
    private String locationPrecision;

    @Column(name = "status", nullable = false, length = 16)
    private String status;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "processing_token")
    private UUID processingToken;

    @Column(name = "processing_started_at")
    private Instant processingStartedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "ready_at")
    private Instant readyAt;

    protected Album() {
    }

    public Album(
            UUID id,
            UUID userId,
            String title,
            String layout,
            String locationPrecision,
            Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.kind = KIND_JOURNEY;
        this.title = title;
        this.layout = layout;
        this.locationPrecision = locationPrecision;
        this.status = STATUS_PENDING;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getKind() {
        return kind;
    }

    public String getTitle() {
        return title;
    }

    public String getLayout() {
        return layout;
    }

    public String getLocationPrecision() {
        return locationPrecision;
    }

    public String getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public UUID getProcessingToken() {
        return processingToken;
    }

    public Instant getProcessingStartedAt() {
        return processingStartedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getReadyAt() {
        return readyAt;
    }

    public void updateTitle(String title, Instant now) {
        this.title = title;
        this.updatedAt = now;
    }

    public void requestRecompose(String newLayout, Instant now) {
        if (newLayout != null) {
            this.layout = newLayout;
        }
        this.status = STATUS_PENDING;
        this.errorCode = null;
        this.processingToken = null;
        this.processingStartedAt = null;
        this.readyAt = null;
        this.updatedAt = now;
    }

    public void markReady(Instant now) {
        this.status = STATUS_READY;
        this.errorCode = null;
        this.processingToken = null;
        this.processingStartedAt = null;
        this.readyAt = now;
        this.updatedAt = now;
    }

    public void markFailed(String errorCode, Instant now) {
        this.status = STATUS_FAILED;
        this.errorCode = truncateErrorCode(errorCode);
        this.processingToken = null;
        this.processingStartedAt = null;
        this.readyAt = null;
        this.updatedAt = now;
    }

    private static String truncateErrorCode(String code) {
        if (code == null || code.isBlank()) {
            return "ALBUM_COMPOSE_FAILED";
        }
        String trimmed = code.trim();
        return trimmed.length() > 60 ? trimmed.substring(0, 60) : trimmed;
    }
}
