package vn.edu.usth.hanoilens.modules.destination;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Published read access to the stamp catalogue (table {@code stamps}, owned by the destination module).
 * Which stamps a user has collected is the visit module's data ({@code user_stamps}).
 * Missing catalogue rows are created on first use, idempotently, so a new destination or landmark never needs a
 * manual step before it can hand out a stamp.
 */
public interface StampCatalogueApi {

    /** kind is HERITAGE or LANDMARK; {@code landmarkId} is null for a heritage stamp. */
    record StampRef(UUID id, UUID destinationId, UUID landmarkId, String kind, String name, String artworkUrl) {
    }

    /** One destination with its heritage stamp and landmark stamps (landmark stamps ordered by name). */
    record DestinationStamps(UUID destinationId, String destinationName, StampRef heritageStamp,
            List<StampRef> landmarkStamps) {
    }

    /** The heritage stamp of a PUBLISHED destination, or empty if the destination is not published. */
    Optional<StampRef> heritageStamp(UUID destinationId);

    /** The stamp of a landmark of a PUBLISHED destination, or empty. */
    Optional<StampRef> landmarkStamp(UUID landmarkId);

    /** Every PUBLISHED destination with its stamps, ordered by destination name. Creates missing rows first. */
    List<DestinationStamps> catalogue();
}
