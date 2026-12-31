package vn.edu.usth.hanoilens.modules.event.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "cultural_events")
public class CulturalEvent {

    public static final String STATUS_APPROVED = "APPROVED";

    @Id
    private UUID id;

    @Column(name = "destination_id")
    private UUID destinationId;

    @Column(nullable = false, length = 240)
    private String title;

    private String description;

    @Column(name = "title_vi", length = 240)
    private String titleVi;

    @Column(name = "description_vi")
    private String descriptionVi;

    @Column(name = "title_en", length = 240)
    private String titleEn;

    @Column(name = "description_en")
    private String descriptionEn;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Column(name = "venue_name", nullable = false, length = 200)
    private String venueName;

    @Column(name = "source_url", nullable = false)
    private String sourceUrl;

    @Column(name = "extracted_at", nullable = false)
    private Instant extractedAt;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "source_id")
    private UUID sourceId;

    @Column(name = "import_id")
    private UUID importId;

    @Column(length = 64)
    private String fingerprint;

    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected CulturalEvent() {
    }

    public UUID getId() { return id; }
    public UUID getDestinationId() { return destinationId; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getTitleVi() { return titleVi; }
    public String getDescriptionVi() { return descriptionVi; }
    public String getTitleEn() { return titleEn; }
    public String getDescriptionEn() { return descriptionEn; }

    /** Resolves localized title for "en" or "vi", falling back cleanly to the canonical title. */
    public String titleFor(String lang) {
        if ("en".equals(lang)) {
            return hasText(titleEn) ? titleEn : title;
        }
        return hasText(titleVi) ? titleVi : title;
    }

    /** Resolves localized description for "en" or "vi", falling back cleanly to the canonical description. */
    public String descriptionFor(String lang) {
        if ("en".equals(lang)) {
            return hasText(descriptionEn) ? descriptionEn : description;
        }
        return hasText(descriptionVi) ? descriptionVi : description;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
    public Instant getStartsAt() { return startsAt; }
    public Instant getEndsAt() { return endsAt; }
    public String getVenueName() { return venueName; }
    public String getSourceUrl() { return sourceUrl; }
    public Instant getExtractedAt() { return extractedAt; }
    public String getStatus() { return status; }
}
