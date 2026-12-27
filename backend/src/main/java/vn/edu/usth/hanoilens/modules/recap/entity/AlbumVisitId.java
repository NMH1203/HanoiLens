package vn.edu.usth.hanoilens.modules.recap.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class AlbumVisitId implements Serializable {

    @Column(name = "album_id", nullable = false)
    private UUID albumId;

    @Column(name = "visit_id", nullable = false)
    private UUID visitId;

    protected AlbumVisitId() {
    }

    public AlbumVisitId(UUID albumId, UUID visitId) {
        this.albumId = albumId;
        this.visitId = visitId;
    }

    public UUID getAlbumId() {
        return albumId;
    }

    public UUID getVisitId() {
        return visitId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AlbumVisitId that)) {
            return false;
        }
        return Objects.equals(albumId, that.albumId) && Objects.equals(visitId, that.visitId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(albumId, visitId);
    }
}
