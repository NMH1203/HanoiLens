package vn.edu.usth.hanoilens.modules.visit.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.edu.usth.hanoilens.modules.visit.entity.Visit;

public interface VisitRepository extends JpaRepository<Visit, UUID> {

    /** Every private read is scoped by the authenticated user (BOLA): a foreign id is simply "not found". */
    Optional<Visit> findByIdAndUserId(UUID id, UUID userId);

    List<Visit> findByUserIdAndIdIn(UUID userId, Collection<UUID> ids);

    Optional<Visit> findFirstByUserIdAndStatusIn(UUID userId, Collection<String> statuses);

    /**
     * Atomic state transition guarded by the expected current status; returns 0 when the visit was not in one
     * of {@code from} (lost race / illegal transition), so a visit can never be ended or stamped twice.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Visit j set j.status = :to, j.pausedAt = :pausedAt, j.endedAt = :endedAt, "
            + "j.endNote = :note, j.updatedAt = :now "
            + "where j.id = :id and j.userId = :userId and j.status in :from")
    int transition(@Param("id") UUID id, @Param("userId") UUID userId, @Param("from") Collection<String> from,
            @Param("to") String to, @Param("pausedAt") Instant pausedAt, @Param("endedAt") Instant endedAt,
            @Param("note") String note, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Visit j set j.autoRecapPending = :pending where j.id = :id")
    int setAutoRecapPending(@Param("id") UUID id, @Param("pending") boolean pending);

    @Query("""
            SELECT j FROM Visit j
             WHERE j.status = 'ENDED'
               AND j.autoRecapPending = true
             ORDER BY j.endedAt ASC, j.id ASC
            """)
    List<Visit> findEndedVisitsPendingAutoRecap(Pageable pageable);
}
