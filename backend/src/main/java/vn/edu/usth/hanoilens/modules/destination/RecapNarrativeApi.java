package vn.edu.usth.hanoilens.modules.destination;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Published application-service interface exposing grounded Model 2 Historical RAG story narrative
 * generation for completed journey recaps (ARCHITECTURE.md §11.3, §14, Task T39).
 */
public interface RecapNarrativeApi {

    record NarrativeRequest(
            UUID destinationId,
            String destinationSlug,
            String destinationName,
            List<UUID> unlockedLandmarkIds,
            int photoCount,
            List<String> activeEventTitles,
            String endNote
    ) {
    }

    /**
     * Attempts to generate a short grounded historical story narrative using Model 2 (RAG).
     * Returns {@link Optional#empty()} when RAG narrative generation is disabled, no reviewed
     * historical chunks exist for the destination, the response is ungrounded, or the external AI
     * runtime is offline — allowing the caller to fall back cleanly to a deterministic summary.
     */
    Optional<String> generateJourneyNarrative(NarrativeRequest request);
}
