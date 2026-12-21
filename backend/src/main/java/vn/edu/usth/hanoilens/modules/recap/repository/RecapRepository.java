package vn.edu.usth.hanoilens.modules.recap.repository;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.edu.usth.hanoilens.modules.recap.entity.Recap;

public interface RecapRepository extends JpaRepository<Recap, UUID> {

    /** Every private read is scoped by the authenticated user (BOLA prevention). */
    Optional<Recap> findByIdAndUserId(UUID id, UUID userId);

    /**
     * Acquires a single-row {@code FOR UPDATE} lock on an owned recap so {@code PATCH} updates
     * serialize cleanly with async {@code markReady} transitions (prevents lost updates).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Recap r WHERE r.id = :id AND r.userId = :userId")
    Optional<Recap> findByIdAndUserIdForUpdate(@Param("id") UUID id, @Param("userId") UUID userId);

    /** Single-row {@code FOR UPDATE} lock for isolated worker state transitions. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Recap r WHERE r.id = :id")
    Optional<Recap> findByIdForUpdate(@Param("id") UUID id);

    Optional<Recap> findByVisitIdAndUserId(UUID visitId, UUID userId);

    /**
     * Atomically transitions a recap from {@code PENDING} to {@code PROCESSING}. Returns {@code 0}
     * if another worker already claimed it or the row no longer exists.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Recap r
               SET r.status = :processingStatus,
                   r.errorCode = null,
                   r.processingToken = :token,
                   r.processingStartedAt = :startedAt
             WHERE r.id = :id
               AND r.status = :pendingStatus
            """)
    int markProcessingIfPending(
            @Param("id") UUID id,
            @Param("pendingStatus") String pendingStatus,
            @Param("processingStatus") String processingStatus,
            @Param("token") UUID token,
            @Param("startedAt") Instant startedAt);

    /**
     * Atomically resets an owned recap to {@code PENDING} for regeneration unless it is currently
     * {@code PROCESSING}.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Recap r
               SET r.status = :pendingStatus,
                   r.errorCode = null,
                   r.processingToken = null,
                   r.processingStartedAt = null
             WHERE r.id = :id
               AND r.userId = :userId
               AND r.status <> :processingStatus
            """)
    int resetToPendingIfNotProcessing(
            @Param("id") UUID id,
            @Param("userId") UUID userId,
            @Param("pendingStatus") String pendingStatus,
            @Param("processingStatus") String processingStatus);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Recap r
               SET r.status = :pendingStatus,
                   r.errorCode = null,
                   r.processingToken = null,
                   r.processingStartedAt = null
             WHERE r.id = :id
               AND r.status = :readyStatus
               AND r.userEdited = false
            """)
    int resetToPendingIfReadyAndUnedited(
            @Param("id") UUID id,
            @Param("readyStatus") String readyStatus,
            @Param("pendingStatus") String pendingStatus);

    /**
     * Finds interrupted journey recaps stuck in {@code PENDING} or {@code PROCESSING} older than
     * {@code createdBefore}, leveraging the partial index {@code idx_recaps_pending}.
     */
    @Query("""
            SELECT r FROM Recap r
             WHERE r.status IN :statuses
               AND r.recapType = 'JOURNEY'
               AND r.visitId IS NOT NULL
               AND COALESCE(r.processingStartedAt, r.createdAt) <= :createdBefore
             ORDER BY r.createdAt ASC, r.id ASC
            """)
    List<Recap> findInterruptedJourneyRecaps(
            @Param("statuses") Collection<String> statuses,
            @Param("createdBefore") Instant createdBefore,
            Pageable pageable);

    /**
     * Atomically reclaims an abandoned {@code PROCESSING} recap back to {@code PENDING} so the
     * normal {@link #markProcessingIfPending} claim path can safely re-run it.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Recap r
               SET r.status = :pendingStatus,
                   r.errorCode = null,
                   r.processingToken = null,
                   r.processingStartedAt = null
             WHERE r.id = :id
               AND r.status = :processingStatus
               AND COALESCE(r.processingStartedAt, r.createdAt) <= :cutoff
            """)
    int reclaimProcessingToPending(
            @Param("id") UUID id,
            @Param("processingStatus") String processingStatus,
            @Param("pendingStatus") String pendingStatus,
            @Param("cutoff") Instant cutoff);
}
