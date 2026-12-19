package vn.edu.usth.hanoilens.modules.recap.repository;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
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
                   r.errorCode = null
             WHERE r.id = :id
               AND r.status = :pendingStatus
            """)
    int markProcessingIfPending(
            @Param("id") UUID id,
            @Param("pendingStatus") String pendingStatus,
            @Param("processingStatus") String processingStatus);

    /**
     * Atomically resets an owned recap to {@code PENDING} for regeneration unless it is currently
     * {@code PROCESSING}.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Recap r
               SET r.status = :pendingStatus,
                   r.errorCode = null
             WHERE r.id = :id
               AND r.userId = :userId
               AND r.status <> :processingStatus
            """)
    int resetToPendingIfNotProcessing(
            @Param("id") UUID id,
            @Param("userId") UUID userId,
            @Param("pendingStatus") String pendingStatus,
            @Param("processingStatus") String processingStatus);
}
