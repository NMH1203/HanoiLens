package vn.edu.usth.hanoilens.modules.visit.dto;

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

    /** The {@code Visit} schema of openapi.yaml (landmarkCount / photoCount arrive with the media and destination counts). */
    public record VisitView(UUID id, DestinationBrief destination, String status, Instant startedAt, Instant pausedAt,
            Instant endedAt, int unlockedLandmarkCount, LocationPrecision locationPrecision, Instant createdAt,
            Instant updatedAt) {
    }

    public record VisitedLandmark(UUID landmarkId, UUID recognitionId, Instant unlockedAt) {
    }

    /** The {@code VisitDetail} schema is the Visit fields plus {@code landmarks}, flat (openapi allOf). */
    public record VisitDetail(UUID id, DestinationBrief destination, String status, Instant startedAt,
            Instant pausedAt, Instant endedAt, int unlockedLandmarkCount, LocationPrecision locationPrecision,
            Instant createdAt, Instant updatedAt, List<VisitedLandmark> landmarks) {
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

    /** openapi StampRef; filled by T38 when stamps are collected. */
    public record StampRef(UUID id, String kind, UUID landmarkId, String artworkUrl) {
    }

    /** openapi UnlockLandmarkEnvelope data; {@code stampCollected} is null when the stamp was already owned. */
    public record UnlockLandmarkResponse(UnlockedLandmark landmark, StampRef stampCollected) {
    }
}
