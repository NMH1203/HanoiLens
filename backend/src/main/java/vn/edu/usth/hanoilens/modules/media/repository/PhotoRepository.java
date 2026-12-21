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
import vn.edu.usth.hanoilens.modules.media.entity.Photo;

public interface PhotoRepository extends JpaRepository<Photo, UUID> {

    /** Private resource: every access scoped by userId (BOLA prevention). */
    Optional<Photo> findByIdAndUserId(UUID id, UUID userId);

    /**
     * Acquires a single-row {@code FOR UPDATE} lock prior to deletion so concurrent async
     * processing transitions ({@link #markReadyIfProcessing}) serialize cleanly with deletion
     * and cannot leave orphaned derived S3 objects.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Photo p WHERE p.id = :id AND p.userId = :userId")
    Optional<Photo> findByIdAndUserIdForUpdate(
            @Param("id") UUID id,
            @Param("userId") UUID userId);

    /**
     * Atomically transitions a photo from {@code PROCESSING} to {@code READY}. Returns {@code 0}
     * if the row was deleted or already left {@code PROCESSING}, signalling the async worker to
     * clean up newly uploaded derived objects.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Photo p
               SET p.processingStatus = :readyStatus,
                   p.processingErrorCode = null,
                   p.thumbnailAssetUrl = :thumbnailAssetUrl,
                   p.previewAssetUrl = :previewAssetUrl,
                   p.processedAt = :processedAt,
                   p.sharpnessScore = :sharpnessScore,
                   p.perceptualHash = :perceptualHash
             WHERE p.id = :id
               AND p.processingStatus = :processingStatus
            """)
    int markReadyIfProcessing(
            @Param("id") UUID id,
            @Param("processingStatus") String processingStatus,
            @Param("readyStatus") String readyStatus,
            @Param("thumbnailAssetUrl") String thumbnailAssetUrl,
            @Param("previewAssetUrl") String previewAssetUrl,
            @Param("processedAt") Instant processedAt,
            @Param("sharpnessScore") Double sharpnessScore,
            @Param("perceptualHash") String perceptualHash);

    @Query("""
            SELECT p FROM Photo p
            WHERE p.visitId = :visitId AND p.userId = :userId
            ORDER BY p.capturedAt ASC, p.id ASC
            """)
    List<Photo> findFirstPageByVisitIdAndUserId(
            @Param("visitId") UUID visitId,
            @Param("userId") UUID userId,
            Pageable pageable);

    @Query("""
            SELECT p FROM Photo p
            WHERE p.visitId = :visitId AND p.userId = :userId
              AND (p.capturedAt > :cursorAt OR (p.capturedAt = :cursorAt AND p.id > :cursorId))
            ORDER BY p.capturedAt ASC, p.id ASC
            """)
    List<Photo> findPageAfterCursorByVisitIdAndUserId(
            @Param("visitId") UUID visitId,
            @Param("userId") UUID userId,
            @Param("cursorAt") Instant cursorAt,
            @Param("cursorId") UUID cursorId,
            Pageable pageable);

    @Query("""
            SELECT p FROM Photo p
            WHERE p.visitId = :visitId
              AND p.userId = :userId
              AND p.processingStatus = 'READY'
            ORDER BY p.capturedAt ASC, p.id ASC
            """)
    List<Photo> findReadyByVisitIdAndUserIdOrderByCapturedAtAscIdAsc(
            @Param("visitId") UUID visitId,
            @Param("userId") UUID userId);

    List<Photo> findByUserIdAndIdIn(UUID userId, Collection<UUID> ids);

    boolean existsByVisitIdAndUserIdAndProcessingStatusIn(
            UUID visitId, UUID userId, Collection<String> statuses);
}
