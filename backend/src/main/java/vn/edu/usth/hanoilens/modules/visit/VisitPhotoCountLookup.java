package vn.edu.usth.hanoilens.modules.visit;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Port the visit module uses to attach {@code photoCount} to Visit responses without depending on media.
 * Implemented by the media module (which already depends on visit), keeping Spring Modulith cycle-free.
 */
public interface VisitPhotoCountLookup {

    /** Counts READY, non-deleted photos per visitId in a single batch query. */
    Map<UUID, Integer> countReadyPhotosByVisitIds(Collection<UUID> visitIds);

    default int countReadyPhotos(UUID visitId) {
        return countReadyPhotosByVisitIds(List.of(visitId)).getOrDefault(visitId, 0);
    }
}
