package vn.edu.usth.hanoilens.modules.recap.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class RecapPhotoId implements Serializable {

    @Column(name = "recap_id", nullable = false)
    private UUID recapId;

    @Column(name = "photo_id", nullable = false)
    private UUID photoId;

    protected RecapPhotoId() {
    }

    public RecapPhotoId(UUID recapId, UUID photoId) {
        this.recapId = recapId;
        this.photoId = photoId;
    }

    public UUID getRecapId() {
        return recapId;
    }

    public UUID getPhotoId() {
        return photoId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof RecapPhotoId that)) {
            return false;
        }
        return Objects.equals(recapId, that.recapId) && Objects.equals(photoId, that.photoId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(recapId, photoId);
    }
}
