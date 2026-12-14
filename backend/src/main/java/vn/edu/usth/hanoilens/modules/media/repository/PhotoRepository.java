package vn.edu.usth.hanoilens.modules.media.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;

public interface PhotoRepository extends JpaRepository<Photo, UUID> {

    /** Private resource: every access scoped by userId (BOLA prevention). */
    Optional<Photo> findByIdAndUserId(UUID id, UUID userId);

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
}
