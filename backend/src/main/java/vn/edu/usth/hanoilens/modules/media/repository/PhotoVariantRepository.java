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
import vn.edu.usth.hanoilens.modules.media.entity.PhotoVariant;

public interface PhotoVariantRepository extends JpaRepository<PhotoVariant, UUID> {

    /** Every private variant read is scoped by the authenticated user (BOLA prevention). */
    Optional<PhotoVariant> findByIdAndUserId(UUID id, UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM PhotoVariant v WHERE v.id = :id")
    Optional<PhotoVariant> findByIdForUpdate(@Param("id") UUID id);

    List<PhotoVariant> findByPhotoIdAndUserIdOrderByCreatedAtAscIdAsc(UUID photoId, UUID userId);

    List<PhotoVariant> findByPhotoIdInAndUserIdOrderByCreatedAtAscIdAsc(Collection<UUID> photoIds, UUID userId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PhotoVariant v
               SET v.status = :processingStatus,
                   v.errorCode = null,
                   v.processingToken = :token,
                   v.processingStartedAt = :startedAt
             WHERE v.id = :id
               AND v.status = :pendingStatus
            """)
    int markProcessingIfPending(
            @Param("id") UUID id,
            @Param("pendingStatus") String pendingStatus,
            @Param("processingStatus") String processingStatus,
            @Param("token") UUID token,
            @Param("startedAt") Instant startedAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PhotoVariant v
               SET v.status = :readyStatus,
                   v.errorCode = null,
                   v.assetUrl = :assetUrl,
                   v.processedAt = :processedAt,
                   v.processingToken = null,
                   v.processingStartedAt = null
             WHERE v.id = :id
               AND v.status = :processingStatus
               AND v.processingToken = :token
            """)
    int markReadyIfClaimed(
            @Param("id") UUID id,
            @Param("processingStatus") String processingStatus,
            @Param("readyStatus") String readyStatus,
            @Param("token") UUID token,
            @Param("assetUrl") String assetUrl,
            @Param("processedAt") Instant processedAt);

    @Query("""
            SELECT v FROM PhotoVariant v
             WHERE v.status IN :statuses
               AND COALESCE(v.processingStartedAt, v.createdAt) <= :cutoff
             ORDER BY v.createdAt ASC, v.id ASC
            """)
    List<PhotoVariant> findInterruptedVariants(
            @Param("statuses") Collection<String> statuses,
            @Param("cutoff") Instant cutoff,
            Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PhotoVariant v
               SET v.status = :pendingStatus,
                   v.errorCode = null,
                   v.processingToken = null,
                   v.processingStartedAt = null
             WHERE v.id = :id
               AND v.status = :processingStatus
               AND COALESCE(v.processingStartedAt, v.createdAt) <= :cutoff
            """)
    int reclaimProcessingToPending(
            @Param("id") UUID id,
            @Param("processingStatus") String processingStatus,
            @Param("pendingStatus") String pendingStatus,
            @Param("cutoff") Instant cutoff);
}
