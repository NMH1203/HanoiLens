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
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumExport;

public interface AlbumExportRepository extends JpaRepository<AlbumExport, UUID> {

    Optional<AlbumExport> findByIdAndUserId(UUID id, UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM AlbumExport e WHERE e.id = :id")
    Optional<AlbumExport> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Acquires {@code FOR UPDATE} locks on all exports belonging to an album before album deletion
     * so concurrent {@code markReady} workers serialize cleanly and never orphan derived S3 objects.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM AlbumExport e WHERE e.albumId = :albumId AND e.userId = :userId")
    List<AlbumExport> findByAlbumIdAndUserIdForUpdate(
            @Param("albumId") UUID albumId,
            @Param("userId") UUID userId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE AlbumExport e
               SET e.status = :processingStatus,
                   e.errorCode = null,
                   e.processingToken = :token,
                   e.processingStartedAt = :startedAt
             WHERE e.id = :id
               AND e.status = :pendingStatus
            """)
    int markProcessingIfPending(
            @Param("id") UUID id,
            @Param("pendingStatus") String pendingStatus,
            @Param("processingStatus") String processingStatus,
            @Param("token") UUID token,
            @Param("startedAt") Instant startedAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE AlbumExport e
               SET e.status = :pendingStatus,
                   e.processingToken = null,
                   e.processingStartedAt = null
             WHERE e.id = :id
               AND e.status = :processingStatus
               AND (e.processingStartedAt IS NULL OR e.processingStartedAt < :cutoff)
            """)
    int reclaimProcessingToPending(
            @Param("id") UUID id,
            @Param("processingStatus") String processingStatus,
            @Param("pendingStatus") String pendingStatus,
            @Param("cutoff") Instant cutoff);

    @Query("""
            SELECT e FROM AlbumExport e
             WHERE e.status IN :statuses
               AND (
                    (e.status = 'PENDING' AND e.requestedAt < :cutoff)
                 OR (e.status = 'PROCESSING' AND (e.processingStartedAt IS NULL OR e.processingStartedAt < :cutoff))
               )
             ORDER BY e.requestedAt ASC
            """)
    List<AlbumExport> findInterruptedExports(
            @Param("statuses") Collection<String> statuses,
            @Param("cutoff") Instant cutoff,
            Pageable pageable);
}
