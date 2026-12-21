package vn.edu.usth.hanoilens.modules.recap.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Auto-generated or regenerated journey/monthly recap (tables defined in V4, V6, V11, V19).
 */
@Entity
@Table(name = "recaps")
public class Recap {

    public static final String TYPE_JOURNEY = "JOURNEY";
    public static final String TYPE_MONTHLY = "MONTHLY";

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";

    private static final int MAX_ERROR_CODE_LENGTH = 60;

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "visit_id")
    private UUID visitId;

    @Column(name = "recap_type", nullable = false, length = 16)
    private String recapType;

    @Column(name = "monthly_period")
    private LocalDate monthlyPeriod;

    @Column(name = "title", length = 120)
    private String title;

    @Column(name = "note", length = 500)
    private String note;

    @Column(name = "summary_text", columnDefinition = "TEXT")
    private String summaryText;

    @Column(name = "generated_at")
    private Instant generatedAt;

    @Column(name = "status", nullable = false, length = 16)
    private String status;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "processing_token")
    private UUID processingToken;

    @Column(name = "processing_started_at")
    private Instant processingStartedAt;

    @Column(name = "user_edited", nullable = false)
    private boolean userEdited;

    protected Recap() {
    }

    public Recap(UUID id, UUID userId, UUID visitId, String recapType, String status, Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.visitId = visitId;
        this.recapType = recapType;
        this.status = status;
        this.createdAt = createdAt;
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

    public String getRecapType() {
        return recapType;
    }

    public LocalDate getMonthlyPeriod() {
        return monthlyPeriod;
    }

    public String getTitle() {
        return title;
    }

    public String getNote() {
        return note;
    }

    public String getSummaryText() {
        return summaryText;
    }

    public Instant getGeneratedAt() {
        return generatedAt;
    }

    public String getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public boolean isClaimedBy(UUID token) {
        return token != null && token.equals(processingToken) && STATUS_PROCESSING.equals(status);
    }

    public boolean isUserEdited() {
        return userEdited;
    }

    public void markUserEdited() {
        this.userEdited = true;
    }

    public void updateTitle(String title) {
        this.title = title;
    }

    public void updateNote(String note) {
        this.note = note;
    }

    public void markReady(String summaryText, Instant generatedAt) {
        if (summaryText == null || summaryText.isBlank()) {
            throw new IllegalArgumentException("summaryText must not be blank for READY recap.");
        }
        if (generatedAt == null) {
            throw new IllegalArgumentException("generatedAt must not be null for READY recap.");
        }
        this.status = STATUS_READY;
        this.errorCode = null;
        this.summaryText = summaryText;
        this.generatedAt = generatedAt;
        this.processingToken = null;
        this.processingStartedAt = null;
    }

    public void markFailed(String errorCode) {
        String safe = (errorCode == null || errorCode.isBlank()) ? "RECAP_GENERATION_FAILED" : errorCode.trim();
        this.status = STATUS_FAILED;
        this.processingToken = null;
        this.processingStartedAt = null;
        this.errorCode = safe.length() > MAX_ERROR_CODE_LENGTH
                ? safe.substring(0, MAX_ERROR_CODE_LENGTH)
                : safe;
    }
}
