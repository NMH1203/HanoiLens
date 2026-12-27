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
import vn.edu.usth.hanoilens.modules.recap.entity.Album;

public interface AlbumRepository extends JpaRepository<Album, UUID> {

    Optional<Album> findByIdAndUserId(UUID id, UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Album a WHERE a.id = :id AND a.userId = :userId")
    Optional<Album> findByIdAndUserIdForUpdate(@Param("id") UUID id, @Param("userId") UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Album a WHERE a.id = :id")
    Optional<Album> findByIdForUpdate(@Param("id") UUID id);

    List<Album> findByUserIdOrderByCreatedAtDescIdDesc(UUID userId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Album a
               SET a.status = :processingStatus,
                   a.errorCode = null,
                   a.processingToken = :token,
                   a.processingStartedAt = :startedAt,
                   a.updatedAt = :startedAt
             WHERE a.id = :id
               AND a.status = :pendingStatus
            """)
    int markProcessingIfPending(
            @Param("id") UUID id,
            @Param("pendingStatus") String pendingStatus,
            @Param("processingStatus") String processingStatus,
            @Param("token") UUID token,
            @Param("startedAt") Instant startedAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Album a
               SET a.status = :pendingStatus,
                   a.processingToken = null,
                   a.processingStartedAt = null
             WHERE a.id = :id
               AND a.status = :processingStatus
               AND (a.processingStartedAt IS NULL OR a.processingStartedAt < :cutoff)
            """)
    int reclaimProcessingToPending(
            @Param("id") UUID id,
            @Param("processingStatus") String processingStatus,
            @Param("pendingStatus") String pendingStatus,
            @Param("cutoff") Instant cutoff);

    @Query("""
            SELECT a FROM Album a
             WHERE a.status IN :statuses
               AND (
                    (a.status = 'PENDING' AND a.updatedAt < :cutoff)
                 OR (a.status = 'PROCESSING' AND (a.processingStartedAt IS NULL OR a.processingStartedAt < :cutoff))
               )
             ORDER BY a.createdAt ASC
            """)
    List<Album> findInterruptedAlbums(
            @Param("statuses") Collection<String> statuses,
            @Param("cutoff") Instant cutoff,
            Pageable pageable);
}
