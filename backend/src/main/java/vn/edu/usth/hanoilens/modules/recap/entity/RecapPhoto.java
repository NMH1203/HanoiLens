package vn.edu.usth.hanoilens.modules.recap.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "recap_photos")
public class RecapPhoto {

    @EmbeddedId
    private RecapPhotoId id;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    protected RecapPhoto() {
    }

    public RecapPhoto(UUID recapId, UUID photoId, int sortOrder) {
        this.id = new RecapPhotoId(recapId, photoId);
        this.sortOrder = sortOrder;
    }

    public RecapPhotoId getId() {
        return id;
    }

    public UUID getRecapId() {
        return id.getRecapId();
    }

    public UUID getPhotoId() {
        return id.getPhotoId();
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
