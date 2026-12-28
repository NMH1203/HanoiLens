package vn.edu.usth.hanoilens.modules.visit.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.entity.Visit;
import vn.edu.usth.hanoilens.modules.visit.repository.VisitJdbcRepository;
import vn.edu.usth.hanoilens.modules.visit.repository.VisitRepository;

@Service
@Transactional(readOnly = true)
class VisitApiImpl implements VisitApi {

    private final VisitRepository visits;

    private final VisitJdbcRepository jdbc;

    private final VisitService visitService;

    VisitApiImpl(VisitRepository visits, VisitJdbcRepository jdbc, VisitService visitService) {
        this.visits = visits;
        this.jdbc = jdbc;
        this.visitService = visitService;
    }

    @Override
    public Set<UUID> findUnlockedLandmarkIds(UUID userId, UUID destinationId) {
        return jdbc.findUnlockedLandmarkIds(userId, destinationId);
    }

    @Override
    public Set<UUID> findAllUnlockedLandmarkIds(UUID userId) {
        return jdbc.findAllUnlockedLandmarkIds(userId);
    }

    @Override
    public List<AutoRecapPendingVisit> findVisitsPendingAutoRecap(int limit) {
        int safeLimit = Math.max(1, limit);
        return visits.findEndedVisitsPendingAutoRecap(PageRequest.of(0, safeLimit)).stream()
                .map(v -> new AutoRecapPendingVisit(v.getId(), v.getUserId(), v.getDestinationId(), v.getEndedAt()))
                .toList();
    }

    @Override
    @Transactional
    public void markAutoRecapCreated(UUID visitId) {
        visits.setAutoRecapPending(visitId, false);
    }

    @Override
    @Transactional
    public HeritageUnlockResult startOrReuseVisitByRecognition(
            UUID userId,
            UUID destinationId,
            UUID landmarkId,
            UUID recognitionId,
            String locationPrecision) {
        return visitService.startOrReuseByRecognition(
                userId, destinationId, landmarkId, recognitionId, locationPrecision);
    }

    @Override
    public Optional<VisitRef> findOwnedVisit(UUID userId, UUID visitId) {
        return visits.findByIdAndUserId(visitId, userId)
                .map(v -> new VisitRef(v.getId(), v.getUserId(), v.getDestinationId(), v.getStatus(), v.getLocationPrecision()));
    }

    @Override
    public Optional<VisitRecapContext> findVisitContext(UUID userId, UUID visitId) {
        return visits.findByIdAndUserId(visitId, userId).map(this::toRecapContext);
    }

    @Override
    public Map<UUID, VisitRecapContext> findVisitContexts(UUID userId, Collection<UUID> visitIds) {
        if (visitIds == null || visitIds.isEmpty()) {
            return Map.of();
        }
        Set<UUID> uniqueIds = new HashSet<>(visitIds);
        List<Visit> found = visits.findByUserIdAndIdIn(userId, uniqueIds);
        if (found.isEmpty()) {
            return Map.of();
        }
        List<UUID> foundIds = found.stream().map(Visit::getId).toList();
        Map<UUID, List<UUID>> landmarksByVisit = jdbc.findVisitedLandmarkIdsByVisitIds(foundIds);
        Map<UUID, VisitRecapContext> out = new HashMap<>();
        for (Visit visit : found) {
            out.put(visit.getId(), new VisitRecapContext(
                    visit.getId(),
                    visit.getUserId(),
                    visit.getDestinationId(),
                    visit.getStartedAt(),
                    visit.getEndedAt(),
                    visit.getEndNote(),
                    landmarksByVisit.getOrDefault(visit.getId(), List.of())
            ));
        }
        return out;
    }

    private VisitRecapContext toRecapContext(Visit visit) {
        List<UUID> landmarkIds = jdbc.findLandmarkVisits(visit.getId()).stream()
                .map(VisitJdbcRepository.LandmarkVisit::landmarkId)
                .toList();
        return new VisitRecapContext(
                visit.getId(),
                visit.getUserId(),
                visit.getDestinationId(),
                visit.getStartedAt(),
                visit.getEndedAt(),
                visit.getEndNote(),
                landmarkIds
        );
    }
}
