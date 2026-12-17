package vn.edu.usth.hanoilens.modules.visit.service;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.repository.VisitJdbcRepository;
import vn.edu.usth.hanoilens.modules.visit.repository.VisitRepository;

@Service
@Transactional(readOnly = true)
class VisitApiImpl implements VisitApi {

    private final VisitRepository visits;

    private final VisitJdbcRepository jdbc;

    VisitApiImpl(VisitRepository visits, VisitJdbcRepository jdbc) {
        this.visits = visits;
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> findUnlockedLandmarkIds(UUID userId, UUID destinationId) {
        return jdbc.findUnlockedLandmarkIds(userId, destinationId);
    }

    @Override
    public Optional<VisitRef> findOwnedVisit(UUID userId, UUID visitId) {
        return visits.findByIdAndUserId(visitId, userId)
                .map(v -> new VisitRef(v.getId(), v.getUserId(), v.getDestinationId(), v.getStatus(), v.getLocationPrecision()));
    }
}
