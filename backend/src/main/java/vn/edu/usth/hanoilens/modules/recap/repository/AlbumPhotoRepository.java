package vn.edu.usth.hanoilens.modules.recap.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumPhoto;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumPhotoId;

public interface AlbumPhotoRepository extends JpaRepository<AlbumPhoto, AlbumPhotoId> {

    List<AlbumPhoto> findByIdAlbumIdOrderBySortOrderAsc(UUID albumId);

    List<AlbumPhoto> findByIdAlbumIdInOrderByIdAlbumIdAscSortOrderAsc(Collection<UUID> albumIds);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM AlbumPhoto ap WHERE ap.id.albumId = :albumId")
    void deleteByAlbumId(@Param("albumId") UUID albumId);
}
