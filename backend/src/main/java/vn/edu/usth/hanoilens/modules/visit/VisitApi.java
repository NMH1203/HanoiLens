package vn.edu.usth.hanoilens.modules.visit;

import java.util.Optional;
import java.util.UUID;

/**
 * Published application-service interface of the visit module.
 */
public interface VisitApi {

    record VisitRef(UUID id, UUID userId, UUID destinationId, String status, String locationPrecision) {
    }

    /**
     * Finds a visit owned by {@code userId}.
     * Returns empty if not found or owned by a different user (BOLA).
     */
    Optional<VisitRef> findOwnedVisit(UUID userId, UUID visitId);
}
