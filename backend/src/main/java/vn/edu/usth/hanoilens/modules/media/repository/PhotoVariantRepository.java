package vn.edu.usth.hanoilens.modules.media.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoVariant;

public interface PhotoVariantRepository extends JpaRepository<PhotoVariant, UUID> {

    /** Every private variant read is scoped by the authenticated user (BOLA prevention). */
    Optional<PhotoVariant> findByIdAndUserId(UUID id, UUID userId);

    List<PhotoVariant> findByPhotoIdAndUserIdOrderByCreatedAtAscIdAsc(UUID photoId, UUID userId);

    List<PhotoVariant> findByPhotoIdInAndUserIdOrderByCreatedAtAscIdAsc(Collection<UUID> photoIds, UUID userId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PhotoVariant v
               SET v.status = :processingStatus,
                   v.errorCode = null
             WHERE v.id = :id
               AND v.status = :pendingStatus
            """)
    int markProcessingIfPending(
            @Param("id") UUID id,
            @Param("pendingStatus") String pendingStatus,
            @Param("processingStatus") String processingStatus);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PhotoVariant v
               SET v.status = :readyStatus,
                   v.errorCode = null,
                   v.assetUrl = :assetUrl,
                   v.processedAt = :processedAt
             WHERE v.id = :id
               AND v.status = :processingStatus
            """)
    int markReadyIfProcessing(
            @Param("id") UUID id,
            @Param("processingStatus") String processingStatus,
            @Param("readyStatus") String readyStatus,
            @Param("assetUrl") String assetUrl,
            @Param("processedAt") Instant processedAt);
}
