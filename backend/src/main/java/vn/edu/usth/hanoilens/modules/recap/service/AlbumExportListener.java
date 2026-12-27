package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.DestinationRef;
import vn.edu.usth.hanoilens.modules.media.MediaApi;
import vn.edu.usth.hanoilens.modules.media.MediaApi.AlbumPhotoRef;
import vn.edu.usth.hanoilens.modules.recap.config.RecapAsyncConfig;
import vn.edu.usth.hanoilens.modules.recap.entity.Album;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumExport;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumPhoto;
import vn.edu.usth.hanoilens.modules.recap.entity.Recap;
import vn.edu.usth.hanoilens.modules.recap.entity.RecapPhoto;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumExportRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumPhotoRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapPhotoRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapRepository;
import vn.edu.usth.hanoilens.modules.recap.service.AlbumExportRenderer.ExportPayload;
import vn.edu.usth.hanoilens.modules.recap.service.AlbumExportRenderer.ExportSection;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRecapContext;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Asynchronous album export worker rendering {@code JPEG_ZIP} or {@code PDF} archives from
 * EXIF-stripped derived photo variants and uploading to claim-fenced storage keys
 * {@code albums/{userId}/exports/{exportId}-{claimToken}.{zip|pdf}} (Task T49).
 */
@Component
@ConditionalOnProperty(
        prefix = "hanoilens.recap",
        name = "async-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class AlbumExportListener {

    private static final Logger log = LoggerFactory.getLogger(AlbumExportListener.class);

    public static final String CODE_ALBUM_NOT_FOUND = "ALBUM_NOT_FOUND";
    public static final String CODE_NO_EXPORTABLE_PHOTOS = "NO_EXPORTABLE_PHOTOS";
    public static final String CODE_EXPORT_FAILED = "ALBUM_EXPORT_FAILED";

    private final AlbumExportRepository albumExports;
    private final AlbumRepository albums;
    private final AlbumPhotoRepository albumPhotos;
    private final RecapRepository recaps;
    private final RecapPhotoRepository recapPhotos;
    private final AlbumExportStateService stateService;
    private final AlbumExportRenderer renderer;
    private final AlbumLocationFormatter locationFormatter;
    private final MediaApi mediaApi;
    private final VisitApi visitApi;
    private final DestinationApi destinationApi;

    public AlbumExportListener(
            AlbumExportRepository albumExports,
            AlbumRepository albums,
            AlbumPhotoRepository albumPhotos,
            RecapRepository recaps,
            RecapPhotoRepository recapPhotos,
            AlbumExportStateService stateService,
            AlbumExportRenderer renderer,
            AlbumLocationFormatter locationFormatter,
            MediaApi mediaApi,
            VisitApi visitApi,
            DestinationApi destinationApi) {
        this.albumExports = albumExports;
        this.albums = albums;
        this.albumPhotos = albumPhotos;
        this.recaps = recaps;
        this.recapPhotos = recapPhotos;
        this.stateService = stateService;
        this.renderer = renderer;
        this.locationFormatter = locationFormatter;
        this.mediaApi = mediaApi;
        this.visitApi = visitApi;
        this.destinationApi = destinationApi;
    }

    @Async(RecapAsyncConfig.ALBUM_EXPORT_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAlbumExportRequested(AlbumExportRequested event) {
        if (event == null || event.exportId() == null || event.userId() == null) {
            return;
        }
        processExport(event.exportId(), event.userId());
    }

    @Async(RecapAsyncConfig.ALBUM_EXPORT_TASK_EXECUTOR)
    public void processExportAsync(UUID exportId, UUID userId) {
        processExport(exportId, userId);
    }

    public void processExport(UUID exportId, UUID userId) {
        UUID claimToken = Ids.newId();
        if (!stateService.markProcessingIfPending(exportId, claimToken)) {
            return;
        }

        String uploadedUri = null;
        try {
            Optional<AlbumExport> exportOpt = albumExports.findByIdAndUserId(exportId, userId);
            if (exportOpt.isEmpty()) {
                return;
            }
            AlbumExport export = exportOpt.get();

            Optional<ExportPayload> payloadOpt = buildExportPayload(export);
            if (payloadOpt.isEmpty()) {
                stateService.markFailed(exportId, claimToken, CODE_ALBUM_NOT_FOUND);
                return;
            }
            ExportPayload payload = payloadOpt.get();
            if (payload.sections().isEmpty()) {
                stateService.markFailed(exportId, claimToken, CODE_NO_EXPORTABLE_PHOTOS);
                return;
            }

            boolean isPdf = AlbumExport.FORMAT_PDF.equals(export.getFormat());
            byte[] artifactBytes = isPdf ? renderer.renderPdf(payload) : renderer.renderZip(payload);
            String extension = isPdf ? "pdf" : "zip";
            String contentType = isPdf ? "application/pdf" : "application/zip";
            String objectKey = "albums/" + userId + "/exports/" + exportId + "-" + claimToken + "." + extension;

            uploadedUri = mediaApi.storeDerivedExport(objectKey, artifactBytes, contentType);
            boolean transitioned = stateService.markReady(exportId, claimToken, uploadedUri);
            if (!transitioned) {
                // Album/export deleted or claim superseded while rendering: clean up orphaned artifact.
                mediaApi.deleteStoredObject(uploadedUri);
                log.info("Album export deleted or superseded before READY; cleaned up artifact: exportId={}", exportId);
            }
        } catch (RuntimeException ex) {
            if (uploadedUri != null) {
                mediaApi.deleteStoredObject(uploadedUri);
            }
            log.error("Async album export failed: exportId={} exception={}",
                    exportId, ex.getClass().getSimpleName());
            stateService.markFailed(exportId, claimToken, CODE_EXPORT_FAILED);
        }
    }

    private Optional<ExportPayload> buildExportPayload(AlbumExport export) {
        UUID userId = export.getUserId();
        if (export.getAlbumId() != null) {
            Optional<Album> albumOpt = albums.findByIdAndUserId(export.getAlbumId(), userId);
            if (albumOpt.isEmpty()) {
                return Optional.empty();
            }
            Album album = albumOpt.get();
            List<AlbumPhoto> entries = albumPhotos.findByIdAlbumIdOrderBySortOrderAsc(album.getId());
            List<UUID> photoIds = entries.stream().map(AlbumPhoto::getPhotoId).toList();
            return Optional.of(assemblePayload(
                    userId, album.getTitle(), album.getLayout(), album.getLocationPrecision(), photoIds));
        }

        if (export.getRecapId() != null) {
            Optional<Recap> recapOpt = recaps.findByIdAndUserId(export.getRecapId(), userId)
                    .filter(r -> Recap.TYPE_JOURNEY.equals(r.getRecapType()));
            if (recapOpt.isEmpty()) {
                return Optional.empty();
            }
            Recap recap = recapOpt.get();
            List<RecapPhoto> entries = recapPhotos.findByIdRecapIdOrderBySortOrderAsc(recap.getId());
            List<UUID> photoIds = entries.stream().map(RecapPhoto::getPhotoId).toList();
            List<AlbumPhotoRef> refs = mediaApi.findOwnedAlbumPhotos(userId, photoIds);
            String precision = locationFormatter.strictestAlbumPrecision(
                    refs.stream().map(AlbumPhotoRef::locationPrecision).toList());
            String title = (recap.getTitle() != null && !recap.getTitle().isBlank())
                    ? recap.getTitle()
                    : resolveDestinationTitle(userId, recap.getVisitId(), precision);
            return Optional.of(assemblePayload(userId, title, Album.LAYOUT_TIMELINE, precision, photoIds));
        }
        return Optional.empty();
    }

    private String resolveDestinationTitle(UUID userId, UUID visitId, String precision) {
        if (visitId == null) {
            return "Album tự động";
        }
        String fallbackLabel = visitApi.findVisitContext(userId, visitId)
                .map(VisitRecapContext::destinationId)
                .flatMap(destinationApi::findPublishedDestination)
                .map(dest -> locationFormatter.formatDestinationLabel(precision, dest))
                .orElse("");
        return !fallbackLabel.isBlank() ? fallbackLabel : "Album tự động";
    }

    private ExportPayload assemblePayload(
            UUID userId,
            String title,
            String layout,
            String albumPrecision,
            List<UUID> orderedPhotoIds) {
        if (orderedPhotoIds.isEmpty()) {
            return new ExportPayload(title, layout, albumPrecision, List.of());
        }
        Map<UUID, AlbumPhotoRef> refsById = mediaApi.findOwnedAlbumPhotos(userId, orderedPhotoIds).stream()
                .collect(Collectors.toMap(AlbumPhotoRef::id, p -> p));

        Set<UUID> visitIds = refsById.values().stream()
                .map(AlbumPhotoRef::visitId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, VisitRecapContext> visits = visitApi.findVisitContexts(userId, visitIds);

        Set<UUID> destIds = new HashSet<>();
        refsById.values().stream().map(AlbumPhotoRef::destinationId).filter(Objects::nonNull).forEach(destIds::add);
        visits.values().stream().map(VisitRecapContext::destinationId).filter(Objects::nonNull).forEach(destIds::add);
        Map<UUID, DestinationRef> destinations = destIds.isEmpty()
                ? Map.of()
                : destinationApi.findPublishedDestinations(destIds).stream()
                        .collect(Collectors.toMap(DestinationRef::id, d -> d, (a, b) -> a));

        List<ExportSection> sections = new ArrayList<>();
        UUID currentDestId = null;
        boolean hasCurrent = false;
        Instant firstCapturedAt = null;
        List<byte[]> currentBytes = new ArrayList<>();

        for (UUID photoId : orderedPhotoIds) {
            AlbumPhotoRef ref = refsById.get(photoId);
            if (ref == null) {
                continue;
            }
            Optional<byte[]> derivedBytes = mediaApi.loadDerivedPhotoBytes(userId, photoId);
            if (derivedBytes.isEmpty()) {
                continue;
            }
            UUID destId = ref.destinationId();
            if (destId == null) {
                VisitRecapContext vc = visits.get(ref.visitId());
                destId = vc != null ? vc.destinationId() : null;
            }
            if (hasCurrent && !Objects.equals(currentDestId, destId)) {
                sections.add(buildSection(albumPrecision, currentDestId, destinations, firstCapturedAt, currentBytes));
                currentBytes = new ArrayList<>();
                firstCapturedAt = null;
            }
            currentDestId = destId;
            hasCurrent = true;
            if (firstCapturedAt == null || (ref.capturedAt() != null && ref.capturedAt().isBefore(firstCapturedAt))) {
                firstCapturedAt = ref.capturedAt();
            }
            currentBytes.add(derivedBytes.get());
        }

        if (hasCurrent && !currentBytes.isEmpty()) {
            sections.add(buildSection(albumPrecision, currentDestId, destinations, firstCapturedAt, currentBytes));
        }

        return new ExportPayload(title, layout, albumPrecision, sections);
    }

    private ExportSection buildSection(
            String albumPrecision,
            UUID destinationId,
            Map<UUID, DestinationRef> destinations,
            Instant capturedAt,
            List<byte[]> bytesList) {
        DestinationRef dest = destinationId == null ? null : destinations.get(destinationId);
        String locationLine = locationFormatter.formatExportLocationLine(albumPrecision, dest);
        return new ExportSection(locationLine, capturedAt, List.copyOf(bytesList));
    }
}
