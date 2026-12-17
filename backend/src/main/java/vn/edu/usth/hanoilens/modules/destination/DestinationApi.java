package vn.edu.usth.hanoilens.modules.destination;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Published application-service interface of the destination module. */
public interface DestinationApi {

    record DestinationRef(UUID id, String slug, String name, String district) {
    }

    /** Public place data for other modules (event venues). Coordinates are null for polygon-only geofences. */
    record PlaceRef(UUID id, String name, String district, Double latitude, Double longitude) {
    }

    record LandmarkRef(UUID id, UUID destinationId, String name, boolean checkpoint) {
    }

    /** Public geographic coordinates (WGS84) of a landmark or destination. */
    record GeoPosition(double latitude, double longitude) {
    }

    /** Only PUBLISHED destinations are visible to other modules and to end users. */
    Optional<DestinationRef> findPublishedDestination(UUID destinationId);

    List<DestinationRef> findPublishedDestinations(java.util.Collection<UUID> destinationIds);

    Optional<LandmarkRef> findLandmark(UUID landmarkId);

    /** Every landmark belonging to a destination, ordered by name. */
    List<LandmarkRef> findLandmarksByDestination(UUID destinationId);

    /** Landmarks the user must check in to complete a visit (landmarks.is_checkpoint). */
    List<LandmarkRef> findCheckpoints(UUID destinationId);

    List<PlaceRef> findPublishedPlaces(Collection<UUID> destinationIds);

    /** Public positions of the given landmarks; landmarks without stored coordinates are omitted. */
    Map<UUID, GeoPosition> findLandmarkPositions(Collection<UUID> landmarkIds);

    /** Ids of published destinations whose geofence is within {@code radiusMeters} of the point, nearest first. */
    List<UUID> findPublishedDestinationIdsNear(double latitude, double longitude, int radiusMeters, int limit);

    /** Ids of published destinations in a district (exact, case-insensitive match). */
    List<UUID> findPublishedDestinationIdsByDistrict(String district);

    /**
     * Atomically consumes an arrival check owned by {@code userId} for {@code destinationId}.
     *
     * @throws vn.edu.usth.hanoilens.shared.ApiException 422 ARRIVAL_REQUIRED if the check is missing, not owned,
     *         for another destination, not INSIDE or already used; 422 ARRIVAL_CHECK_EXPIRED if it expired.
     */
    void consumeArrivalCheck(UUID userId, UUID destinationId, UUID arrivalCheckId, UUID visitId);
}
