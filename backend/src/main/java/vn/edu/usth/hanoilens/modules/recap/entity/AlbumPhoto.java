package vn.edu.usth.hanoilens.modules.recap.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "album_photos")
public class AlbumPhoto {

    @EmbeddedId
    private AlbumPhotoId id;

    @Column(name = "visit_id", nullable = false)
    private UUID visitId;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    protected AlbumPhoto() {
    }

    public AlbumPhoto(UUID albumId, UUID photoId, UUID visitId, int sortOrder) {
        this.id = new AlbumPhotoId(albumId, photoId);
        this.visitId = visitId;
        this.sortOrder = sortOrder;
    }

    public AlbumPhotoId getId() {
        return id;
    }

    public UUID getAlbumId() {
        return id.getAlbumId();
    }

    public UUID getPhotoId() {
        return id.getPhotoId();
    }

    public UUID getVisitId() {
        return visitId;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }
}
