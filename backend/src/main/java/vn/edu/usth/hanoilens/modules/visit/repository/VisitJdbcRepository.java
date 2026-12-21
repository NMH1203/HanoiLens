package vn.edu.usth.hanoilens.modules.visit.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Set-based SQL for the check-in join table (visit_landmarks). Writes are idempotent
 * ({@code ON CONFLICT DO NOTHING}), so retries and races cannot create duplicates. Stamps arrive with T38.
 */
@Repository
public class VisitJdbcRepository {

    private final JdbcTemplate jdbc;

    VisitJdbcRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true if a new unlock row was created, false if the landmark was already unlocked on this visit. */
    public boolean insertLandmarkVisit(UUID visitId, UUID landmarkId, UUID recognitionId, Instant visitedAt) {
        return jdbc.update("""
                INSERT INTO visit_landmarks (visit_id, landmark_id, recognition_id, visited_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (visit_id, landmark_id) DO NOTHING
                """, visitId, landmarkId, recognitionId, Timestamp.from(visitedAt)) == 1;
    }

    /** @return true if the stamp was newly collected, false if the user already owned it. */
    public boolean collectStamp(UUID userId, UUID stampId, UUID visitId) {
        return jdbc.update("""
                INSERT INTO user_stamps (user_id, stamp_id, visit_id, awarded_at) VALUES (?, ?, ?, now())
                ON CONFLICT (user_id, stamp_id) DO NOTHING
                """, userId, stampId, visitId) == 1;
    }

    /** The stamps one user owns: stampId -> when it was collected. */
    public java.util.Map<UUID, Instant> findCollectedStamps(UUID userId) {
        java.util.Map<UUID, Instant> collected = new java.util.HashMap<>();
        jdbc.query("SELECT stamp_id, awarded_at FROM user_stamps WHERE user_id = ?", rs -> {
            collected.put(rs.getObject("stamp_id", UUID.class), rs.getTimestamp("awarded_at").toInstant());
        }, userId);
        return collected;
    }

    public record LandmarkVisit(UUID landmarkId, UUID recognitionId, Instant visitedAt) {
    }

    /** Every landmark checked in on one visit, oldest first (single query, no N+1). */
    public List<LandmarkVisit> findLandmarkVisits(UUID visitId) {
        return jdbc.query("""
                SELECT landmark_id, recognition_id, visited_at FROM visit_landmarks
                 WHERE visit_id = ? ORDER BY visited_at, landmark_id
                """, (rs, i) -> new LandmarkVisit(rs.getObject("landmark_id", UUID.class),
                rs.getObject("recognition_id", UUID.class), rs.getTimestamp("visited_at").toInstant()), visitId);
    }

    public Set<UUID> findVisitedLandmarkIds(UUID visitId) {
        return jdbc.query("SELECT landmark_id FROM visit_landmarks WHERE visit_id = ?",
                (rs, i) -> rs.getObject("landmark_id", UUID.class), visitId).stream().collect(Collectors.toSet());
    }

    /** Landmarks one user has unlocked at one destination, across all of their visits there. */
    public Set<UUID> findUnlockedLandmarkIds(UUID userId, UUID destinationId) {
        return jdbc.query("""
                SELECT DISTINCT vl.landmark_id FROM visit_landmarks vl
                  JOIN visits v ON v.id = vl.visit_id
                 WHERE v.user_id = ? AND v.destination_id = ?
                """, (rs, i) -> rs.getObject("landmark_id", UUID.class), userId, destinationId)
                .stream().collect(Collectors.toSet());
    }

    /** Every landmark one user has unlocked across all of their visits (API.md §7, Task T48). */
    public Set<UUID> findAllUnlockedLandmarkIds(UUID userId) {
        return jdbc.query("""
                SELECT DISTINCT vl.landmark_id FROM visit_landmarks vl
                  JOIN visits v ON v.id = vl.visit_id
                 WHERE v.user_id = ?
                """, (rs, i) -> rs.getObject("landmark_id", UUID.class), userId)
                .stream().collect(Collectors.toSet());
    }

    /** Visited-landmark counts for a page of visits: rows of visitId -> count. */
    public java.util.Map<UUID, Integer> countVisitedLandmarks(Collection<UUID> visitIds) {
        java.util.Map<UUID, Integer> counts = new java.util.HashMap<>();
        if (visitIds.isEmpty()) {
            return counts;
        }
        String placeholders = visitIds.stream().map(id -> "?").collect(Collectors.joining(","));
        jdbc.query("SELECT visit_id, count(*) AS n FROM visit_landmarks WHERE visit_id IN ("
                        + placeholders + ") GROUP BY visit_id",
                rs -> {
                    counts.put(rs.getObject("visit_id", UUID.class), rs.getInt("n"));
                }, visitIds.toArray());
        return counts;
    }

    /** Batch-loads visited landmark IDs for a page of visits in a single query (no N+1). */
    public java.util.Map<UUID, List<UUID>> findVisitedLandmarkIdsByVisitIds(Collection<UUID> visitIds) {
        java.util.Map<UUID, List<UUID>> byVisit = new java.util.HashMap<>();
        if (visitIds.isEmpty()) {
            return byVisit;
        }
        String placeholders = visitIds.stream().map(id -> "?").collect(Collectors.joining(","));
        jdbc.query("SELECT visit_id, landmark_id FROM visit_landmarks WHERE visit_id IN ("
                        + placeholders + ") ORDER BY visited_at, landmark_id",
                rs -> {
                    UUID visitId = rs.getObject("visit_id", UUID.class);
                    UUID landmarkId = rs.getObject("landmark_id", UUID.class);
                    byVisit.computeIfAbsent(visitId, k -> new java.util.ArrayList<>()).add(landmarkId);
                }, visitIds.toArray());
        return byVisit;
    }
}
