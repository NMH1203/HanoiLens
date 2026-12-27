package vn.edu.usth.hanoilens.modules.recap.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "album_visits")
public class AlbumVisit {

    @EmbeddedId
    private AlbumVisitId id;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    protected AlbumVisit() {
    }

    public AlbumVisit(UUID albumId, UUID visitId, int sortOrder) {
        this.id = new AlbumVisitId(albumId, visitId);
        this.sortOrder = sortOrder;
    }

    public AlbumVisitId getId() {
        return id;
    }

    public UUID getAlbumId() {
        return id.getAlbumId();
    }

    public UUID getVisitId() {
        return id.getVisitId();
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
