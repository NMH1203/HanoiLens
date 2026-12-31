package vn.edu.usth.hanoilens.modules.visit.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import vn.edu.usth.hanoilens.shared.LocationPrecision;

/** Request/response shapes of docs/API.md §7. */
public final class VisitDtos {

    private VisitDtos() {
    }

    public record StartVisitRequest(@NotNull UUID destinationId, @NotNull UUID arrivalCheckId,
            @NotNull LocationPrecision locationPrecision) {
    }

    public record EndVisitRequest(Instant endedAt, @Size(max = 500) String note) {
    }

    /** openapi UnlockLandmarkRequest: the recognition result that proves the user photographed the landmark. */
    public record UnlockLandmarkRequest(@NotBlank String recognitionId) {
    }

    public record DestinationBrief(UUID id, String name) {
    }

    /** The {@code Visit} schema of openapi.yaml (includes READY photoCount for Travel Journal summaries). */
    public record VisitView(UUID id, DestinationBrief destination, String status, Instant startedAt, Instant pausedAt,
            Instant endedAt, int unlockedLandmarkCount, int photoCount, LocationPrecision locationPrecision,
            Instant createdAt, Instant updatedAt) {
    }

    public record VisitedLandmark(UUID landmarkId, UUID recognitionId, Instant unlockedAt) {
    }

    /** The {@code VisitDetail} schema is the Visit fields plus {@code landmarks}, flat (openapi allOf). */
    public record VisitDetail(UUID id, DestinationBrief destination, String status, Instant startedAt,
            Instant pausedAt, Instant endedAt, int unlockedLandmarkCount, int photoCount,
            LocationPrecision locationPrecision, Instant createdAt, Instant updatedAt, List<VisitedLandmark> landmarks) {
    }

    public record EndedVisit(UUID id, String status, Instant endedAt) {
    }

    public record RecapRef(UUID id, String status) {
    }

    public record EndVisitResponse(EndedVisit visit, RecapRef recap) {
    }

    /** The unlocked landmark (subset of openapi Landmark; richer fields come from the destination module). */
    public record UnlockedLandmark(UUID id, UUID destinationId, String name) {
    }

    /** openapi StampRef: a stamp just collected. landmarkId and artworkUrl are left out when absent. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record StampRef(UUID id, String kind, UUID landmarkId, String artworkUrl) {
    }

    /** openapi UnlockLandmarkEnvelope data; {@code stampCollected} is null when the stamp was already owned. */
    public record UnlockLandmarkResponse(UnlockedLandmark landmark, StampRef stampCollected) {
    }

    /** openapi StartVisitEnvelope data: the Visit fields plus the heritage stamp collected by this visit (or null). */
    public record StartVisitResponse(UUID id, DestinationBrief destination, String status, Instant startedAt,
            Instant pausedAt, Instant endedAt, int unlockedLandmarkCount, int photoCount,
            LocationPrecision locationPrecision, Instant createdAt, Instant updatedAt, StampRef stampCollected) {

        public static StartVisitResponse of(VisitView v, StampRef stampCollected) {
            return new StartVisitResponse(v.id(), v.destination(), v.status(), v.startedAt(), v.pausedAt(),
                    v.endedAt(), v.unlockedLandmarkCount(), v.photoCount(), v.locationPrecision(), v.createdAt(),
                    v.updatedAt(), stampCollected);
        }
    }

    /** openapi CollectedStamp (null fields are left out). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CollectedStamp(UUID id, UUID landmarkId, boolean collected, Instant collectedAt, String artworkUrl) {
    }

    /** One element of the StampCollectionEnvelope: a destination with its heritage and landmark stamps. */
    public record DestinationStampsView(DestinationBrief destination, CollectedStamp heritageStamp,
            List<CollectedStamp> landmarkStamps) {
    }
}
