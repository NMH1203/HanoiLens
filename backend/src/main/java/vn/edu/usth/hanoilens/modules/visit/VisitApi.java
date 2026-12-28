package vn.edu.usth.hanoilens.modules.visit;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Published application-service interface of the visit module.
 */
public interface VisitApi {

    record VisitRef(UUID id, UUID userId, UUID destinationId, String status, String locationPrecision) {
    }

    /** Context of a visit needed to compose and display a destination journey recap. */
    record VisitRecapContext(
            UUID visitId,
            UUID userId,
            UUID destinationId,
            Instant startedAt,
            Instant endedAt,
            String endNote,
            List<UUID> unlockedLandmarkIds
    ) {
    }

    /** Ended visit whose initial synchronous PENDING recap creation failed and requires recovery. */
    record AutoRecapPendingVisit(UUID visitId, UUID userId, UUID destinationId, Instant endedAt) {
    }

    /** Result of starting or reusing a visit via combined GPS + image recognition from Camera. */
    record HeritageUnlockResult(
            UUID visitId,
            UUID destinationId,
            String destinationName,
            boolean newHeritageStamp,
            String stampArtworkUrl
    ) {
    }

    /**
     * Finds a visit owned by {@code userId}.
     * Returns empty if not found or owned by a different user (BOLA).
     */
    Optional<VisitRef> findOwnedVisit(UUID userId, UUID visitId);

    /**
     * Finds recap context for a single visit owned by {@code userId}.
     */
    Optional<VisitRecapContext> findVisitContext(UUID userId, UUID visitId);

    /**
     * Batch-loads recap context for multiple visits owned by {@code userId}.
     */
    Map<UUID, VisitRecapContext> findVisitContexts(UUID userId, Collection<UUID> visitIds);

    /**
     * Landmarks of {@code destinationId} that {@code userId} has unlocked on any of their visits.
     * An unlocked landmark stays unlocked in later visits. Returns an empty set if there are none.
     */
    Set<UUID> findUnlockedLandmarkIds(UUID userId, UUID destinationId);

    /**
     * All landmarks that {@code userId} has unlocked across every heritage visit (Task T48 sticker
     * availability and validation).
     */
    Set<UUID> findAllUnlockedLandmarkIds(UUID userId);

    /**
     * Returns ended visits that requested an automatic journey recap whose initial recap insert failed
     * and still need recovery.
     */
    List<AutoRecapPendingVisit> findVisitsPendingAutoRecap(int limit);

    /** Clears the pending auto-recap recovery flag once a journey recap row exists for the visit. */
    void markAutoRecapCreated(UUID visitId);

    /**
     * Starts a new ACTIVE visit (or reuses an open visit for the same destination) when a heritage is
     * unlocked via combined GPS + image recognition, collecting the heritage stamp and unlocking the
     * recognized landmark if provided.
     */
    HeritageUnlockResult startOrReuseVisitByRecognition(
            UUID userId,
            UUID destinationId,
            UUID landmarkId,
            UUID recognitionId,
            String locationPrecision
    );
}
