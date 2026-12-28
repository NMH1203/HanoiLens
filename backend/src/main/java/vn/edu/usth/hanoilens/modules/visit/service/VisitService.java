package vn.edu.usth.hanoilens.modules.visit.service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.StampCatalogueApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.DestinationRef;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.LandmarkRef;
import vn.edu.usth.hanoilens.modules.identity.IdentityApi;
import vn.edu.usth.hanoilens.modules.identity.UserView;
import vn.edu.usth.hanoilens.modules.visit.RecognitionLookup;
import vn.edu.usth.hanoilens.modules.visit.RecognitionLookup.RecognitionRef;
import vn.edu.usth.hanoilens.modules.visit.VisitEnded;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.DestinationBrief;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.EndVisitRequest;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.EndVisitResponse;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.EndedVisit;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.RecapRef;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.CollectedStamp;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.DestinationStampsView;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.StampRef;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.StartVisitRequest;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.StartVisitResponse;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.UnlockLandmarkResponse;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.UnlockedLandmark;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.VisitDetail;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.VisitView;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.VisitedLandmark;
import vn.edu.usth.hanoilens.modules.visit.entity.Visit;
import vn.edu.usth.hanoilens.modules.visit.repository.VisitQueryRepository;
import vn.edu.usth.hanoilens.modules.visit.repository.VisitRepository;
import vn.edu.usth.hanoilens.modules.visit.repository.VisitJdbcRepository;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Cursors;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.LocationPrecision;
import vn.edu.usth.hanoilens.shared.PagedResponse;

/**
 * Visit lifecycle (docs/API.md §7, ADR 011): ACTIVE <-> PAUSED, then ENDED (terminal; there is no cancelled state).
 * Every method takes the authenticated {@code userId} and scopes by it, so another user's visit is
 * indistinguishable from a missing one (404).
 */
@Service
@Transactional
public class VisitService {

    private static final List<String> OPEN = List.of(Visit.ACTIVE, Visit.PAUSED);
    private static final Duration FUTURE_TOLERANCE = Duration.ofMinutes(2);

    private final VisitRepository visits;
    private final VisitQueryRepository queries;
    private final VisitJdbcRepository jdbc;
    private final DestinationApi destinations;
    private final StampCatalogueApi stamps;
    private final RecognitionLookup recognitions;
    private final IdentityApi identities;
    private final ApplicationEventPublisher events;

    VisitService(VisitRepository visits, VisitQueryRepository queries, VisitJdbcRepository jdbc,
            DestinationApi destinations, StampCatalogueApi stamps, RecognitionLookup recognitions,
            IdentityApi identities, ApplicationEventPublisher events) {
        this.visits = visits;
        this.queries = queries;
        this.jdbc = jdbc;
        this.destinations = destinations;
        this.stamps = stamps;
        this.recognitions = recognitions;
        this.identities = identities;
        this.events = events;
    }

    // ---- start -------------------------------------------------------------------------------------

    public StartVisitResponse start(UUID userId, StartVisitRequest request) {
        destinations.findPublishedDestination(request.destinationId())
                .orElseThrow(() -> ApiException.notFound("Destination not found."));
        if (visits.findFirstByUserIdAndStatusIn(userId, OPEN).isPresent()) {
            throw ApiException.conflict("ACTIVE_VISIT_EXISTS", "An active or paused visit already exists.");
        }
        // Insert first (arrival_checks.visit_id references it), then burn the single-use arrival proof.
        // The partial unique index uq_visits_one_open_per_user still guards the race the check above misses.
        Visit visit = visits.saveAndFlush(new Visit(Ids.newId(), userId, request.destinationId(),
                request.locationPrecision().name(), Instant.now()));
        destinations.consumeArrivalCheck(userId, request.destinationId(), request.arrivalCheckId(), visit.getId());
        // The heritage stamp is collected when the visit is created (ADR 011); null if the user already owns it.
        StampRef collected = collect(userId, visit.getId(), stamps.heritageStamp(request.destinationId()));
        return StartVisitResponse.of(view(visit, 0, lookupDestinations(List.of(visit))), collected);
    }

    /**
     * Starts a new ACTIVE visit (or reuses/resumes an open visit for the same destination) when a user unlocks
     * a heritage site via Camera image recognition combined with optional GPS presence check.
     */
    public vn.edu.usth.hanoilens.modules.visit.VisitApi.HeritageUnlockResult startOrReuseByRecognition(
            UUID userId,
            UUID destinationId,
            UUID landmarkId,
            UUID recognitionId,
            String locationPrecision) {
        DestinationRef dest = destinations.findPublishedDestination(destinationId)
                .orElseThrow(() -> ApiException.notFound("Destination not found."));

        LocationPrecision precision = LocationPrecision.DESTINATION;
        if (locationPrecision != null && !locationPrecision.isBlank()) {
            try {
                precision = LocationPrecision.valueOf(locationPrecision.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                precision = LocationPrecision.DESTINATION;
            }
        }

        Instant now = Instant.now();
        Optional<Visit> existingOpen = visits.findFirstByUserIdAndStatusIn(userId, OPEN);
        Visit visit;
        StampRef heritageStamp = null;
        if (existingOpen.isPresent()) {
            visit = existingOpen.get();
            if (!visit.getDestinationId().equals(destinationId)) {
                throw ApiException.conflict("ACTIVE_VISIT_EXISTS", "An active or paused visit already exists.");
            }
            if (Visit.PAUSED.equals(visit.getStatus())) {
                move(visit, List.of(Visit.PAUSED), Visit.ACTIVE, null, null, null, now);
            }
        } else {
            visit = visits.saveAndFlush(new Visit(Ids.newId(), userId, destinationId, precision.name(), now));
            heritageStamp = collect(userId, visit.getId(), stamps.heritageStamp(destinationId));
        }

        if (landmarkId != null && recognitionId != null) {
            boolean created = jdbc.insertLandmarkVisit(visit.getId(), landmarkId, recognitionId, now);
            if (created) {
                collect(userId, visit.getId(), stamps.landmarkStamp(landmarkId));
            }
        }

        return new vn.edu.usth.hanoilens.modules.visit.VisitApi.HeritageUnlockResult(
                visit.getId(),
                destinationId,
                dest.name(),
                heritageStamp != null,
                heritageStamp == null ? null : heritageStamp.artworkUrl()
        );
    }

    /** Collects a catalogue stamp for the user; returns it only when it was newly collected. */
    private StampRef collect(UUID userId, UUID visitId, Optional<StampCatalogueApi.StampRef> stamp) {
        if (stamp.isEmpty() || !jdbc.collectStamp(userId, stamp.get().id(), visitId)) {
            return null;
        }
        StampCatalogueApi.StampRef s = stamp.get();
        return new StampRef(s.id(), s.kind(), s.landmarkId(), s.artworkUrl());
    }

    // ---- stamp collection --------------------------------------------------------------------------

    /**
     * The caller's stamp collection (GET /me/stamps): every published destination with its heritage stamp and landmark
     * stamps, each marked collected or not for THIS user only.
     */
    public List<DestinationStampsView> stampCollection(UUID userId) {
        Map<UUID, Instant> owned = jdbc.findCollectedStamps(userId);
        return stamps.catalogue().stream().map(d -> new DestinationStampsView(
                new DestinationBrief(d.destinationId(), d.destinationName()),
                collectedStamp(d.heritageStamp(), owned),
                d.landmarkStamps().stream().map(l -> collectedStamp(l, owned)).toList())).toList();
    }

    private static CollectedStamp collectedStamp(StampCatalogueApi.StampRef stamp, Map<UUID, Instant> owned) {
        Instant at = owned.get(stamp.id());
        return new CollectedStamp(stamp.id(), stamp.landmarkId(), at != null, at, stamp.artworkUrl());
    }

    // ---- reads -------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Optional<VisitView> active(UUID userId) {
        return visits.findFirstByUserIdAndStatusIn(userId, OPEN).map(this::toView);
    }

    @Transactional(readOnly = true)
    public PagedResponse<VisitView> list(UUID userId, String status, UUID destinationId, Instant startedAfter,
            Instant startedBefore, String cursor, Integer requestedLimit) {
        int limit = Cursors.limit(requestedLimit);
        if (status != null && !List.of(Visit.ACTIVE, Visit.PAUSED, Visit.ENDED).contains(status)) {
            throw ApiException.badRequest("INVALID_STATUS", "status must be ACTIVE, PAUSED or ENDED.");
        }
        List<Visit> rows = queries.findForUser(userId, new VisitQueryRepository.Filter(status, destinationId,
                startedAfter, startedBefore, Cursors.decodeKeyset(cursor)), limit);
        boolean hasMore = rows.size() > limit;
        List<Visit> page = hasMore ? rows.subList(0, limit) : rows;

        Map<UUID, DestinationRef> refs = lookupDestinations(page);
        Map<UUID, Integer> counts = jdbc.countVisitedLandmarks(page.stream().map(Visit::getId).toList());
        List<VisitView> views = page.stream().map(j -> view(j, counts.getOrDefault(j.getId(), 0), refs)).toList();
        Visit last = page.isEmpty() ? null : page.get(page.size() - 1);
        return PagedResponse.of(views,
                hasMore && last != null ? Cursors.encodeKeyset(last.getStartedAt(), last.getId()) : null);
    }

    @Transactional(readOnly = true)
    public VisitDetail detail(UUID userId, UUID visitId) {
        Visit j = owned(userId, visitId);
        List<VisitedLandmark> landmarks = jdbc.findLandmarkVisits(j.getId()).stream()
                .map(v -> new VisitedLandmark(v.landmarkId(), v.recognitionId(), v.visitedAt())).toList();
        VisitView v = view(j, landmarks.size(), lookupDestinations(List.of(j)));
        return new VisitDetail(v.id(), v.destination(), v.status(), v.startedAt(), v.pausedAt(), v.endedAt(),
                v.unlockedLandmarkCount(), v.locationPrecision(), v.createdAt(), v.updatedAt(), landmarks);
    }

    // ---- transitions -------------------------------------------------------------------------------

    public VisitView pause(UUID userId, UUID visitId) {
        Visit j = owned(userId, visitId);
        Instant now = Instant.now();
        move(j, List.of(Visit.ACTIVE), Visit.PAUSED, now, null, null, now);
        return toView(owned(userId, visitId));
    }

    public VisitView resume(UUID userId, UUID visitId) {
        Visit j = owned(userId, visitId);
        move(j, List.of(Visit.PAUSED), Visit.ACTIVE, null, null, null, Instant.now());
        return toView(owned(userId, visitId));
    }

    public EndVisitResponse end(UUID userId, UUID visitId, EndVisitRequest request) {
        Visit j = owned(userId, visitId);
        Instant now = Instant.now();
        Instant endedAt = request.endedAt() != null ? request.endedAt() : now;
        if (endedAt.isBefore(j.getStartedAt()) || endedAt.isAfter(now.plus(FUTURE_TOLERANCE))) {
            throw ApiException.invalidField("endedAt", "Must be between the visit start and now.");
        }
        move(j, OPEN, Visit.ENDED, j.getPausedAt(), endedAt, request.note(), now);

        // Stamps are collected on arrival / unlock (T38), not when the visit ends; no rewards (ADR 011).
        EndedVisit ended = new EndedVisit(j.getId(), Visit.ENDED, endedAt);
        boolean autoAlbum = identities.findUser(userId)
                .map(UserView::autoJourneyAlbum)
                .orElse(true);
        if (!autoAlbum) {
            return new EndVisitResponse(ended, null);
        }
        UUID recapId = Ids.newId();
        VisitEnded event = new VisitEnded(userId, j.getId(), recapId, endedAt);
        events.publishEvent(event);
        if (!event.recapCreated()) {
            // Persist auto-recap intent inside the committed visit transaction so recovery can create
            // the missing journey recap later without rolling back the ended visit (T39).
            visits.setAutoRecapPending(j.getId(), true);
        }
        return new EndVisitResponse(ended, event.recapCreated() ? new RecapRef(recapId, "PENDING") : null);
    }

    // ---- landmark unlock ---------------------------------------------------------------------------

    /**
     * Unlocks a landmark of the visit's heritage with a confident recognition (docs/API.md §7, ADR 011).
     * Order of checks: visit ownership (404) -> visit ACTIVE (409) -> landmark exists and belongs to the
     * visit's destination (404 / 422 VALIDATION_ERROR) -> recognition owned by the caller (404) -> recognition
     * is RECOGNIZED for this landmark on a photo of this visit (422 RECOGNITION_REQUIRED).
     *
     * @return the unlocked landmark and whether it was newly unlocked (201) or already present (200)
     */
    public UnlockResult unlockLandmark(UUID userId, UUID visitId, UUID landmarkId, UUID recognitionId) {
        Visit j = owned(userId, visitId);
        if (!Visit.ACTIVE.equals(j.getStatus())) {
            throw ApiException.conflict("VISIT_NOT_ACTIVE", "Landmarks can only be unlocked on an active visit.");
        }
        LandmarkRef landmark = destinations.findLandmark(landmarkId)
                .orElseThrow(() -> ApiException.notFound("Landmark not found."));
        if (!landmark.destinationId().equals(j.getDestinationId())) {
            throw ApiException.invalidField("landmarkId", "The landmark does not belong to this visit's heritage.");
        }

        // Another user's recognition is indistinguishable from a missing one (BOLA, TM-4.1).
        RecognitionRef recognition = recognitions.findRecognition(recognitionId)
                .filter(r -> r.userId().equals(userId))
                .orElseThrow(() -> ApiException.notFound("Recognition not found."));
        if (!recognition.recognized() || !landmark.id().equals(recognition.landmarkId())
                || !j.getId().equals(recognition.visitId())) {
            throw ApiException.unprocessable("RECOGNITION_REQUIRED",
                    "A RECOGNIZED result for this landmark on a photo of this visit is required.");
        }

        boolean created = jdbc.insertLandmarkVisit(j.getId(), landmark.id(), recognition.id(), Instant.now());
        // The landmark stamp is collected the first time the user unlocks this landmark (null if already owned).
        StampRef collected = created ? collect(userId, j.getId(), stamps.landmarkStamp(landmark.id())) : null;
        return new UnlockResult(new UnlockLandmarkResponse(
                new UnlockedLandmark(landmark.id(), landmark.destinationId(), landmark.name()), collected), created);
    }

    public record UnlockResult(UnlockLandmarkResponse body, boolean created) {
    }

    // ---- helpers -----------------------------------------------------------------------------------

    private Visit owned(UUID userId, UUID visitId) {
        return visits.findByIdAndUserId(visitId, userId).orElseThrow(() -> ApiException.notFound("Visit not found."));
    }

    private void move(Visit j, List<String> from, String to, Instant pausedAt, Instant endedAt, String note,
            Instant now) {
        if (!from.contains(j.getStatus())) {
            throw ApiException.conflict("INVALID_VISIT_STATE",
                    "A " + j.getStatus() + " visit cannot become " + to + ".");
        }
        if (visits.transition(j.getId(), j.getUserId(), from, to, pausedAt, endedAt, note, now) == 0) {
            throw ApiException.conflict("INVALID_VISIT_STATE", "The visit changed state concurrently.");
        }
    }

    private VisitView toView(Visit j) {
        return view(j, jdbc.findVisitedLandmarkIds(j.getId()).size(), lookupDestinations(List.of(j)));
    }

    private Map<UUID, DestinationRef> lookupDestinations(List<Visit> page) {
        return destinations.findPublishedDestinations(
                        page.stream().map(Visit::getDestinationId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(DestinationRef::id, d -> d, (a, b) -> a, HashMap::new));
    }

    private static VisitView view(Visit j, int visitedLandmarkCount, Map<UUID, DestinationRef> refs) {
        DestinationRef ref = refs.get(j.getDestinationId());
        return new VisitView(j.getId(), new DestinationBrief(j.getDestinationId(), ref == null ? null : ref.name()),
                j.getStatus(), j.getStartedAt(), j.getPausedAt(), j.getEndedAt(), visitedLandmarkCount,
                LocationPrecision.valueOf(j.getLocationPrecision()), j.getStartedAt(), j.getUpdatedAt());
    }
}
