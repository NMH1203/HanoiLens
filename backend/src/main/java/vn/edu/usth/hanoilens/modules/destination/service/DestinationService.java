package vn.edu.usth.hanoilens.modules.destination.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.dto.DestinationDtos.AiFeatures;
import vn.edu.usth.hanoilens.modules.destination.dto.DestinationDtos.DestinationDetail;
import vn.edu.usth.hanoilens.modules.destination.dto.DestinationDtos.DestinationRefDto;
import vn.edu.usth.hanoilens.modules.destination.dto.DestinationDtos.DestinationSummary;
import vn.edu.usth.hanoilens.modules.destination.dto.DestinationDtos.Geofence;
import vn.edu.usth.hanoilens.modules.destination.dto.DestinationDtos.GeoPoint;
import vn.edu.usth.hanoilens.modules.destination.dto.DestinationDtos.LandmarkDetail;
import vn.edu.usth.hanoilens.modules.destination.dto.DestinationDtos.LandmarkSummary;
import vn.edu.usth.hanoilens.modules.destination.entity.Destination;
import vn.edu.usth.hanoilens.modules.destination.entity.Landmark;
import vn.edu.usth.hanoilens.modules.destination.entity.ReferenceImage;
import vn.edu.usth.hanoilens.modules.destination.repository.DestinationGeoRepository;
import vn.edu.usth.hanoilens.modules.destination.repository.DestinationQueryRepository;
import vn.edu.usth.hanoilens.modules.destination.repository.LandmarkRepository;
import vn.edu.usth.hanoilens.modules.destination.repository.ReferenceImageRepository;
import vn.edu.usth.hanoilens.modules.destination.repository.DestinationRepository;
import vn.edu.usth.hanoilens.modules.destination.repository.LandmarkGeoRepository;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Cursors;
import vn.edu.usth.hanoilens.shared.PagedResponse;

@Service
@Transactional(readOnly = true)
public class DestinationService {

    private final DestinationRepository destinations;
    private final DestinationQueryRepository query;
    private final DestinationGeoRepository geo;
    private final LandmarkRepository landmarks;
    private final LandmarkGeoRepository landmarkGeo;
    private final ReferenceImageRepository images;

    DestinationService(DestinationRepository destinations, DestinationQueryRepository query,
            DestinationGeoRepository geo, LandmarkRepository landmarks, LandmarkGeoRepository landmarkGeo,
            ReferenceImageRepository images) {
        this.destinations = destinations;
        this.query = query;
        this.geo = geo;
        this.landmarks = landmarks;
        this.landmarkGeo = landmarkGeo;
        this.images = images;
    }

    public PagedResponse<DestinationSummary> list(DestinationQueryRepository.Filter filter, String cursor,
            Integer requestedLimit) {
        int limit = Cursors.limit(requestedLimit);
        int offset = Cursors.decodeOffset(cursor);
        List<Destination> rows = query.findPublished(filter, offset, limit);
        boolean hasMore = rows.size() > limit;
        List<Destination> page = hasMore ? rows.subList(0, limit) : rows;
        return PagedResponse.of(summaries(page, Map.of()), hasMore ? Cursors.encodeOffset(offset + limit) : null);
    }

    public PagedResponse<DestinationSummary> nearby(double latitude, double longitude, int radiusMeters,
            String cursor, Integer requestedLimit) {
        int limit = Cursors.limit(requestedLimit);
        int offset = Cursors.decodeOffset(cursor);
        List<DestinationGeoRepository.Distance> rows = geo.findNearbyPublished(latitude, longitude, radiusMeters,
                offset, limit + 1);
        boolean hasMore = rows.size() > limit;
        List<DestinationGeoRepository.Distance> page = hasMore ? rows.subList(0, limit) : rows;

        Map<UUID, Integer> distances = new HashMap<>();
        page.forEach(r -> distances.put(r.destinationId(), (int) Math.round(r.meters())));
        Map<UUID, Destination> byId = destinations.findAllById(distances.keySet()).stream()
                .collect(Collectors.toMap(Destination::getId, Function.identity()));
        List<Destination> ordered = page.stream().map(r -> byId.get(r.destinationId()))
                .filter(java.util.Objects::nonNull).toList();
        return PagedResponse.of(summaries(ordered, distances), hasMore ? Cursors.encodeOffset(offset + limit) : null);
    }

    public DestinationDetail detail(UUID id) {
        Destination d = destinations.findByIdAndStatus(id, Destination.STATUS_PUBLISHED)
                .orElseThrow(() -> ApiException.notFound("Destination not found."));
        return toDetail(d);
    }

    /**
     * Same representation as {@link #detail}, but for any status. Only the administrative service calls this:
     * it is never reachable from a public endpoint, where DRAFT destinations must stay invisible.
     */
    public DestinationDetail detailForAdmin(UUID id) {
        Destination d = destinations.findById(id)
                .orElseThrow(() -> ApiException.notFound("Destination not found."));
        return toDetail(d);
    }

    private DestinationDetail toDetail(Destination d) {
        Geofence geofence = new Geofence(d.getGeofenceType(),
                d.getCenterLat() == null || d.getCenterLng() == null ? null
                        : new GeoPoint(d.getCenterLat(), d.getCenterLng()),
                d.getRadiusM());
        // Both AI entry points are always offered (API §5); the AI adapter reports outages at call time.
        return new DestinationDetail(d.getId(), d.getSlug(), d.getName(), d.getArea(), d.getDistrict(),
                d.getSummary(), d.getHistoryText(), d.getArchitectureText(), d.getSignificanceText(),
                coverImages(List.of(d.getId())).get(d.getId()), d.getBestTime(), d.getEstimatedMinutes(), geofence,
                d.getOpeningHours(), d.getVisitingWindows(), new AiFeatures(true, true),
                landmarks.countByDestinationId(d.getId()));
    }

    /** Editorial (name) order, offset-cursor paginated like the other catalogue lists (openapi LandmarkPage). */
    public PagedResponse<LandmarkSummary> landmarksOf(UUID destinationId, String cursor, Integer requestedLimit) {
        int limit = Cursors.limit(requestedLimit);
        int offset = Cursors.decodeOffset(cursor);
        destinations.findByIdAndStatus(destinationId, Destination.STATUS_PUBLISHED)
                .orElseThrow(() -> ApiException.notFound("Destination not found."));
        List<Landmark> all = landmarks.findByDestinationIdOrderByNameAscIdAsc(destinationId);
        List<Landmark> rows = all.subList(Math.min(offset, all.size()), Math.min(offset + limit, all.size()));
        boolean hasMore = offset + limit < all.size();
        Map<UUID, LandmarkGeoRepository.Position> positions =
                landmarkGeo.positionsOf(rows.stream().map(Landmark::getId).toList());
        List<LandmarkSummary> page = rows.stream()
                .map(l -> new LandmarkSummary(l.getId(), l.getDestinationId(), l.getName(), l.getDescription(),
                        l.isCheckpoint(), toGeoPoint(positions.get(l.getId()))))
                .toList();
        return PagedResponse.of(page, hasMore ? Cursors.encodeOffset(offset + limit) : null);
    }

    public LandmarkDetail landmark(UUID landmarkId) {
        Landmark l = landmarks.findById(landmarkId).orElseThrow(() -> ApiException.notFound("Landmark not found."));
        Destination d = destinations.findByIdAndStatus(l.getDestinationId(), Destination.STATUS_PUBLISHED)
                .orElseThrow(() -> ApiException.notFound("Landmark not found."));   // hidden with its draft parent
        return new LandmarkDetail(l.getId(), l.getDestinationId(), l.getName(), l.getDescription(), l.isCheckpoint(),
                toGeoPoint(landmarkGeo.positionsOf(List.of(l.getId())).get(l.getId())),
                new DestinationRefDto(d.getId(), d.getSlug(), d.getName(), d.getDistrict()));
    }

    // ---- DestinationApi helpers used by the implementation class -----------------------------------

    Optional<Destination> findPublished(UUID id) {
        return destinations.findByIdAndStatus(id, Destination.STATUS_PUBLISHED);
    }

    // ---- mapping -----------------------------------------------------------------------------------

    private static GeoPoint toGeoPoint(LandmarkGeoRepository.Position position) {
        return position == null ? null : new GeoPoint(position.latitude(), position.longitude());
    }

    private List<DestinationSummary> summaries(List<Destination> page, Map<UUID, Integer> distances) {
        List<UUID> ids = page.stream().map(Destination::getId).toList();
        Map<UUID, Long> counts = new HashMap<>();
        if (!ids.isEmpty()) {
            for (Object[] row : landmarks.countByDestinationIds(ids)) {
                counts.put((UUID) row[0], (Long) row[1]);
            }
        }
        Map<UUID, String> covers = coverImages(ids);
        return page.stream()
                .map(d -> new DestinationSummary(d.getId(), d.getSlug(), d.getName(), d.getArea(), d.getDistrict(),
                        d.getSummary(), covers.get(d.getId()), d.getBestTime(), d.getEstimatedMinutes(),
                        counts.getOrDefault(d.getId(), 0L), distances.get(d.getId()), d.isFeatured()))
                .toList();
    }

    private Map<UUID, String> coverImages(Collection<UUID> destinationIds) {
        Map<UUID, String> covers = new HashMap<>();
        if (destinationIds.isEmpty()) {
            return covers;
        }
        for (ReferenceImage img : images.findByDestinationIdInAndImageRole(destinationIds,
                ReferenceImage.ROLE_COVER)) {
            covers.putIfAbsent(img.getDestinationId(), img.getAssetUrl());
        }
        return covers;
    }
}
