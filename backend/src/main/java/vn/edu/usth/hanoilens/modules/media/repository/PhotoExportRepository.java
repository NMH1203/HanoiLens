package vn.edu.usth.hanoilens.modules.media.repository;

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
import vn.edu.usth.hanoilens.modules.media.entity.PhotoExport;

public interface PhotoExportRepository extends JpaRepository<PhotoExport, UUID> {

    /** Every private export read is scoped by the authenticated user (BOLA prevention). */
    Optional<PhotoExport> findByIdAndUserId(UUID id, UUID userId);

    List<PhotoExport> findByPhotoIdAndUserId(UUID photoId, UUID userId);

    /**
     * Acquires row-level {@code FOR UPDATE} locks on all export rows of a photo prior to deletion
     * so concurrent {@link #markReadyIfClaimed} transitions serialize cleanly and cannot orphan S3
     * export files after {@code ON DELETE CASCADE}.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM PhotoExport e WHERE e.photoId = :photoId AND e.userId = :userId")
    List<PhotoExport> findByPhotoIdAndUserIdForUpdate(
            @Param("photoId") UUID photoId,
            @Param("userId") UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM PhotoExport e WHERE e.id = :id")
    Optional<PhotoExport> findByIdForUpdate(@Param("id") UUID id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PhotoExport e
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
            UPDATE PhotoExport e
               SET e.status = :readyStatus,
                   e.errorCode = null,
                   e.exportedAssetUrl = :exportedAssetUrl,
                   e.exportedAt = :exportedAt,
                   e.processingToken = null,
                   e.processingStartedAt = null
             WHERE e.id = :id
               AND e.status = :processingStatus
               AND e.processingToken = :token
            """)
    int markReadyIfClaimed(
            @Param("id") UUID id,
            @Param("processingStatus") String processingStatus,
            @Param("readyStatus") String readyStatus,
            @Param("token") UUID token,
            @Param("exportedAssetUrl") String exportedAssetUrl,
            @Param("exportedAt") Instant exportedAt);

    @Query("""
            SELECT e FROM PhotoExport e
             WHERE e.status IN :statuses
               AND COALESCE(e.processingStartedAt, e.requestedAt) <= :cutoff
             ORDER BY e.requestedAt ASC, e.id ASC
            """)
    List<PhotoExport> findInterruptedExports(
            @Param("statuses") Collection<String> statuses,
            @Param("cutoff") Instant cutoff,
            Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PhotoExport e
               SET e.status = :pendingStatus,
                   e.errorCode = null,
                   e.processingToken = null,
                   e.processingStartedAt = null
             WHERE e.id = :id
               AND e.status = :processingStatus
               AND COALESCE(e.processingStartedAt, e.requestedAt) <= :cutoff
            """)
    int reclaimProcessingToPending(
            @Param("id") UUID id,
            @Param("processingStatus") String processingStatus,
            @Param("pendingStatus") String pendingStatus,
            @Param("cutoff") Instant cutoff);
}
