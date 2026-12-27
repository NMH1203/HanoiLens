package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.media.MediaApi;
import vn.edu.usth.hanoilens.modules.media.MediaApi.ExportView;
import vn.edu.usth.hanoilens.modules.media.MediaApi.SignedExportDownload;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.AlbumExportRequest;
import vn.edu.usth.hanoilens.modules.recap.entity.Album;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumExport;
import vn.edu.usth.hanoilens.modules.recap.entity.Recap;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumExportRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapRepository;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Private service for creating and polling asynchronous album exports ({@code JPEG_ZIP} /
 * {@code PDF}) on both {@code JOURNEY} and {@code DESTINATION} albums (Task T49).
 */
@Service
@Transactional
public class AlbumExportService {

    private final AlbumRepository albums;
    private final RecapRepository recaps;
    private final AlbumExportRepository albumExports;
    private final MediaApi mediaApi;
    private final ApplicationEventPublisher events;

    public AlbumExportService(
            AlbumRepository albums,
            RecapRepository recaps,
            AlbumExportRepository albumExports,
            MediaApi mediaApi,
            ApplicationEventPublisher events) {
        this.albums = albums;
        this.recaps = recaps;
        this.albumExports = albumExports;
        this.mediaApi = mediaApi;
        this.events = events;
    }

    public ExportView createAlbumExport(UUID userId, UUID albumId, AlbumExportRequest request) {
        if (request == null || request.format() == null || !AlbumExport.ALLOWED_FORMATS.contains(request.format())) {
            throw ApiException.invalidField("format", "must be JPEG_ZIP or PDF");
        }

        UUID exportId = Ids.newId();
        Instant now = Instant.now();

        Optional<Album> journeyAlbum = albums.findByIdAndUserId(albumId, userId);
        AlbumExport export;
        if (journeyAlbum.isPresent()) {
            if (!Album.STATUS_READY.equals(journeyAlbum.get().getStatus())) {
                throw ApiException.conflict("ALBUM_NOT_READY",
                        "Album must be READY before it can be exported.");
            }
            export = AlbumExport.forJourneyAlbum(exportId, albumId, userId, request.format(), now);
        } else {
            Optional<Recap> destRecap = recaps.findByIdAndUserId(albumId, userId)
                    .filter(r -> Recap.TYPE_JOURNEY.equals(r.getRecapType()));
            if (destRecap.isEmpty()) {
                throw ApiException.notFound("Album not found.");
            }
            if (!Recap.STATUS_READY.equals(destRecap.get().getStatus())) {
                throw ApiException.conflict("ALBUM_NOT_READY",
                        "Album must be READY before it can be exported.");
            }
            export = AlbumExport.forDestinationRecap(exportId, albumId, userId, request.format(), now);
        }

        albumExports.save(export);
        events.publishEvent(new AlbumExportRequested(exportId, userId));
        return toView(export);
    }

    @Transactional(readOnly = true)
    public Optional<ExportView> findAlbumExport(UUID userId, UUID exportId) {
        return albumExports.findByIdAndUserId(exportId, userId).map(this::toView);
    }

    private ExportView toView(AlbumExport export) {
        String statusUrl = "/v1/exports/" + export.getId();
        String downloadUrl = null;
        Instant expiresAt = null;
        if (AlbumExport.STATUS_READY.equals(export.getStatus())
                && export.getExportedAssetUrl() != null
                && !export.getExportedAssetUrl().isBlank()) {
            Optional<SignedExportDownload> signed = mediaApi.signExportDownload(export.getExportedAssetUrl());
            if (signed.isPresent()) {
                downloadUrl = signed.get().downloadUrl();
                expiresAt = signed.get().expiresAt();
            }
        }
        return new ExportView(export.getId(), export.getStatus(), statusUrl, downloadUrl, expiresAt);
    }
}
