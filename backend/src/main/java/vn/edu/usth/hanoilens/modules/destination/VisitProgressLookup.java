package vn.edu.usth.hanoilens.modules.destination;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Port defined by {@code destination} and implemented by {@code visit} so RAG Q&A can scope retrieval
 * to the caller's unlocked landmarks at a destination without creating a cyclic module dependency.
 */
public interface VisitProgressLookup {

    /** Every landmark ID the user has ever unlocked at {@code destinationId}. */
    Set<UUID> findUnlockedLandmarkIds(UUID userId, UUID destinationId);

    /** Active, paused, or most recent visit of {@code userId} at {@code destinationId}, if any. */
    Optional<UUID> findLatestVisitId(UUID userId, UUID destinationId);
}
