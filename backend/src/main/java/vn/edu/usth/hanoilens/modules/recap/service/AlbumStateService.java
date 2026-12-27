package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.recap.entity.Album;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumPhoto;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumPhotoRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumRepository;

/**
 * Isolated {@code REQUIRES_NEW} state transitions for asynchronous {@code JOURNEY} album
 * composition with claim-token fencing (Task T49).
 */
@Service
public class AlbumStateService {

    private final AlbumRepository albums;
    private final AlbumPhotoRepository albumPhotos;

    public AlbumStateService(AlbumRepository albums, AlbumPhotoRepository albumPhotos) {
        this.albums = albums;
        this.albumPhotos = albumPhotos;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markProcessingIfPending(UUID albumId, UUID claimToken) {
        return albums.markProcessingIfPending(
                albumId,
                Album.STATUS_PENDING,
                Album.STATUS_PROCESSING,
                claimToken,
                Instant.now()) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean reclaimProcessingToPending(UUID albumId, Instant cutoff) {
        return albums.reclaimProcessingToPending(
                albumId,
                Album.STATUS_PROCESSING,
                Album.STATUS_PENDING,
                cutoff) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markReady(UUID albumId, UUID claimToken, List<UUID> orderedPhotoIds) {
        Optional<Album> albumOpt = albums.findByIdForUpdate(albumId);
        if (albumOpt.isEmpty()) {
            return false;
        }
        Album album = albumOpt.get();
        if (!Album.STATUS_PROCESSING.equals(album.getStatus())
                || !Objects.equals(claimToken, album.getProcessingToken())) {
            return false;
        }
        if (orderedPhotoIds != null && !orderedPhotoIds.isEmpty()) {
            List<AlbumPhoto> existing = albumPhotos.findByIdAlbumIdOrderBySortOrderAsc(albumId);
            Map<UUID, AlbumPhoto> byPhotoId = existing.stream()
                    .collect(Collectors.toMap(AlbumPhoto::getPhotoId, p -> p));
            int order = 0;
            for (UUID photoId : orderedPhotoIds) {
                AlbumPhoto entry = byPhotoId.get(photoId);
                if (entry != null) {
                    entry.setSortOrder(order++);
                    albumPhotos.save(entry);
                }
            }
        }
        album.markReady(Instant.now());
        albums.save(album);
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID albumId, UUID claimToken, String errorCode) {
        albums.findByIdForUpdate(albumId).ifPresent(album -> {
            if (Album.STATUS_PROCESSING.equals(album.getStatus())
                    && Objects.equals(claimToken, album.getProcessingToken())) {
                album.markFailed(errorCode, Instant.now());
                albums.save(album);
            }
        });
    }
}
