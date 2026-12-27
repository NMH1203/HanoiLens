package vn.edu.usth.hanoilens.modules.recap.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumVisit;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumVisitId;

public interface AlbumVisitRepository extends JpaRepository<AlbumVisit, AlbumVisitId> {

    List<AlbumVisit> findByIdAlbumIdOrderBySortOrderAsc(UUID albumId);

    List<AlbumVisit> findByIdAlbumIdInOrderByIdAlbumIdAscSortOrderAsc(Collection<UUID> albumIds);
}
