package vn.edu.usth.hanoilens.modules.recap.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.edu.usth.hanoilens.modules.recap.entity.RecapPhoto;
import vn.edu.usth.hanoilens.modules.recap.entity.RecapPhotoId;

public interface RecapPhotoRepository extends JpaRepository<RecapPhoto, RecapPhotoId> {

    List<RecapPhoto> findByIdRecapIdOrderBySortOrderAsc(UUID recapId);

    List<RecapPhoto> findByIdRecapIdInOrderByIdRecapIdAscSortOrderAsc(Collection<UUID> recapIds);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM RecapPhoto rp WHERE rp.id.recapId = :recapId")
    void deleteByRecapId(@Param("recapId") UUID recapId);
}
