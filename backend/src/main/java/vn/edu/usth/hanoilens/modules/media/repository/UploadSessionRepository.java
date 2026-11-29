package vn.edu.usth.hanoilens.modules.media.repository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.edu.usth.hanoilens.modules.media.entity.UploadSession;

public interface UploadSessionRepository extends JpaRepository<UploadSession, UUID> {

    /** Private resource: every access scoped by userId (BOLA prevention). */
    Optional<UploadSession> findByIdAndUserId(UUID id, UUID userId);

    Optional<UploadSession> findByObjectKey(String objectKey);
}
