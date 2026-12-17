package vn.edu.usth.hanoilens.modules.visit.service;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.VisitProgressLookup;

/**
 * Answers {@link VisitProgressLookup} queries from {@code visits} and {@code visit_landmarks} (visit-owned tables).
 */
@Service
class VisitProgressLookupAdapter implements VisitProgressLookup {

    private final JdbcTemplate jdbc;

    VisitProgressLookupAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> findUnlockedLandmarkIds(UUID userId, UUID destinationId) {
        return new HashSet<>(jdbc.query("""
                SELECT DISTINCT vl.landmark_id
                  FROM visit_landmarks vl
                  JOIN visits v ON v.id = vl.visit_id
                 WHERE v.user_id = ? AND v.destination_id = ?
                """, (rs, i) -> rs.getObject("landmark_id", UUID.class), userId, destinationId));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> findLatestVisitId(UUID userId, UUID destinationId) {
        return jdbc.query("""
                SELECT id
                  FROM visits
                 WHERE user_id = ? AND destination_id = ?
                 ORDER BY CASE status WHEN 'ACTIVE' THEN 0 WHEN 'PAUSED' THEN 1 ELSE 2 END, started_at DESC
                 LIMIT 1
                """, (rs, i) -> rs.getObject("id", UUID.class), userId, destinationId).stream().findFirst();
    }
}
