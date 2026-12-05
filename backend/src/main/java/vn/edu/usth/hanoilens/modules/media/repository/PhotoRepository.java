package vn.edu.usth.hanoilens.modules.media.repository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;

public interface PhotoRepository extends JpaRepository<Photo, UUID> {

    /** Private resource: every access scoped by userId (BOLA prevention). */
    Optional<Photo> findByIdAndUserId(UUID id, UUID userId);
}
