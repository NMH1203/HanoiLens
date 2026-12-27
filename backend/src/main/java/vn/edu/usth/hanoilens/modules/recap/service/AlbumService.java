package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.DestinationRef;
import vn.edu.usth.hanoilens.modules.media.MediaApi;
import vn.edu.usth.hanoilens.modules.media.MediaApi.AlbumPhotoRef;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.AlbumCreatedView;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.AlbumSectionPhotoView;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.AlbumSectionView;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.AlbumView;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.CreateAlbumRequest;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.DestinationNameOnly;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.PhotoSummaryView;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.UpdateAlbumRequest;
import vn.edu.usth.hanoilens.modules.recap.entity.Album;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumExport;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumPhoto;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumVisit;
import vn.edu.usth.hanoilens.modules.recap.entity.Recap;
import vn.edu.usth.hanoilens.modules.recap.entity.RecapPhoto;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumExportRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumPhotoRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumQueryRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumVisitRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapPhotoRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapQueryRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapRepository;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRecapContext;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Cursors;
import vn.edu.usth.hanoilens.shared.Cursors.Keyset;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.PagedResponse;

/**
 * Private management service for user-composed {@code JOURNEY} albums and read-only projections
 * of automatic {@code DESTINATION} albums backed by {@code recaps} (Task T49).
 *
 * <p>All cross-module ownership checks go strictly through {@link VisitApi} and {@link MediaApi}
 * (Spring Modulith boundary). Every endpoint enforces owner-only BOLA ({@code 404} on foreign IDs).
 */
@Service
@Transactional
public class AlbumService {

    private static final Set<String> VALID_KINDS = Set.of(Album.KIND_JOURNEY, Album.KIND_DESTINATION);
    private static final Set<String> VALID_STATUSES = Set.of(
            Album.STATUS_PENDING, Album.STATUS_PROCESSING, Album.STATUS_READY, Album.STATUS_FAILED
    );

    public record UpdateAlbumOutcome(boolean recomposing, AlbumView albumView, AlbumCreatedView createdView) {
        static UpdateAlbumOutcome updated(AlbumView view) {
            return new UpdateAlbumOutcome(false, view, null);
        }

        static UpdateAlbumOutcome recomposed(AlbumCreatedView created) {
            return new UpdateAlbumOutcome(true, null, created);
        }
    }

    private final AlbumRepository albums;
    private final AlbumQueryRepository albumQueries;
    private final AlbumVisitRepository albumVisits;
    private final AlbumPhotoRepository albumPhotos;
    private final AlbumExportRepository albumExports;
    private final RecapRepository recaps;
    private final RecapQueryRepository recapQueries;
    private final RecapPhotoRepository recapPhotos;
    private final VisitApi visitApi;
    private final MediaApi mediaApi;
    private final DestinationApi destinationApi;
    private final AlbumLocationFormatter locationFormatter;
    private final ApplicationEventPublisher events;

    public AlbumService(
            AlbumRepository albums,
            AlbumQueryRepository albumQueries,
            AlbumVisitRepository albumVisits,
            AlbumPhotoRepository albumPhotos,
            AlbumExportRepository albumExports,
            RecapRepository recaps,
            RecapQueryRepository recapQueries,
            RecapPhotoRepository recapPhotos,
            VisitApi visitApi,
            MediaApi mediaApi,
            DestinationApi destinationApi,
            AlbumLocationFormatter locationFormatter,
            ApplicationEventPublisher events) {
        this.albums = albums;
        this.albumQueries = albumQueries;
        this.albumVisits = albumVisits;
        this.albumPhotos = albumPhotos;
        this.albumExports = albumExports;
        this.recaps = recaps;
        this.recapQueries = recapQueries;
        this.recapPhotos = recapPhotos;
        this.visitApi = visitApi;
        this.mediaApi = mediaApi;
        this.destinationApi = destinationApi;
        this.locationFormatter = locationFormatter;
        this.events = events;
    }

    public AlbumCreatedView createAlbum(UUID userId, CreateAlbumRequest request) {
        if (request == null) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "Request body is required.");
        }
        String title = validateTitle(request.title());
        String layout = validateLayout(request.layout());
        String locationPrecision = validateLocationPrecision(request.locationPrecision());

        List<UUID> visitIds = parseUniqueIdList(request.visitIds(), "visitIds", 10);
        List<UUID> photoIds = parseUniqueIdList(request.photoIds(), "photoIds", 50);

        // Cross-module ownership checks via VisitApi and MediaApi. Any missing or foreign ID -> 404
        // without revealing which ID failed (docs/API.md §9, SECURITY.md §4).
        Map<UUID, VisitRecapContext> ownedVisits = visitApi.findVisitContexts(userId, visitIds);
        List<AlbumPhotoRef> ownedPhotos = mediaApi.findOwnedAlbumPhotos(userId, photoIds);
        if (ownedVisits.size() != visitIds.size() || ownedPhotos.size() != photoIds.size()) {
            throw ApiException.notFound("Visit or photo not found.");
        }

        Map<UUID, AlbumPhotoRef> photosById = ownedPhotos.stream()
                .collect(Collectors.toMap(AlbumPhotoRef::id, p -> p));
        Set<UUID> allowedVisitSet = new HashSet<>(visitIds);
        validatePhotosBelongToVisitsAndPrecision(photoIds, photosById, allowedVisitSet, locationPrecision);

        UUID albumId = Ids.newId();
        Instant now = Instant.now();
        Album album = new Album(albumId, userId, title, layout, locationPrecision, now);
        albums.save(album);

        int visitOrder = 0;
        for (UUID visitId : visitIds) {
            albumVisits.save(new AlbumVisit(albumId, visitId, visitOrder++));
        }
        int photoOrder = 0;
        for (UUID photoId : photoIds) {
            AlbumPhotoRef photo = photosById.get(photoId);
            albumPhotos.save(new AlbumPhoto(albumId, photoId, photo.visitId(), photoOrder++));
        }

        events.publishEvent(new AlbumComposeRequested(albumId, userId));
        return toCreatedView(album);
    }

    @Transactional(readOnly = true)
    public PagedResponse<AlbumView> listAlbums(
            UUID userId,
            String destinationIdParam,
            String kind,
            String status,
            String cursor,
            Integer requestedLimit) {
        int limit = Cursors.limit(requestedLimit);
        if (kind != null && !VALID_KINDS.contains(kind)) {
            throw ApiException.badRequest("INVALID_ALBUM_KIND", "kind must be DESTINATION or JOURNEY.");
        }
        if (status != null && !VALID_STATUSES.contains(status)) {
            throw ApiException.badRequest("INVALID_STATUS",
                    "status must be PENDING, PROCESSING, READY or FAILED.");
        }
        UUID destinationFilter = null;
        if (destinationIdParam != null && !destinationIdParam.isBlank()) {
            try {
                destinationFilter = UUID.fromString(destinationIdParam.trim());
            } catch (IllegalArgumentException ex) {
                throw ApiException.badRequest("INVALID_DESTINATION_ID", "destinationId must be a valid UUID.");
            }
        }
        Keyset after = Cursors.decodeKeyset(cursor);

        boolean includeJourney = (kind == null || Album.KIND_JOURNEY.equals(kind));
        boolean includeDestination = (kind == null || Album.KIND_DESTINATION.equals(kind));

        int needed = limit + 1;
        List<Album> journeyCandidates = includeJourney
                ? selectJourneyCandidates(userId, status, destinationFilter, after, needed)
                : List.of();

        List<Recap> recapCandidates = includeDestination
                ? selectDestinationRecapCandidates(userId, status, destinationFilter, after, needed)
                : List.of();

        // Merge lightweight metadata and slice to `limit` BEFORE loading/signing any S3 photo URLs.
        record PageCandidate(UUID id, Instant createdAt, Album journeyAlbum, Recap destinationRecap) {
        }
        List<PageCandidate> merged = new ArrayList<>(journeyCandidates.size() + recapCandidates.size());
        for (Album album : journeyCandidates) {
            merged.add(new PageCandidate(album.getId(), album.getCreatedAt(), album, null));
        }
        for (Recap recap : recapCandidates) {
            merged.add(new PageCandidate(recap.getId(), recap.getCreatedAt(), null, recap));
        }
        merged.sort(Comparator.comparing(PageCandidate::createdAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(PageCandidate::id, Comparator.reverseOrder()));

        boolean hasMore = merged.size() > limit;
        List<PageCandidate> pageCandidates = hasMore ? merged.subList(0, limit) : merged;

        List<Album> pageJourneys = pageCandidates.stream()
                .map(PageCandidate::journeyAlbum)
                .filter(Objects::nonNull)
                .toList();
        List<Recap> pageRecaps = pageCandidates.stream()
                .map(PageCandidate::destinationRecap)
                .filter(Objects::nonNull)
                .toList();

        Map<UUID, AlbumView> viewsById = new HashMap<>(pageCandidates.size());
        for (AlbumView view : buildJourneyAlbumViews(userId, pageJourneys)) {
            viewsById.put(view.id(), view);
        }
        for (AlbumView view : buildDestinationAlbumViews(userId, pageRecaps)) {
            viewsById.put(view.id(), view);
        }

        List<AlbumView> page = pageCandidates.stream()
                .map(c -> viewsById.get(c.id()))
                .filter(Objects::nonNull)
                .toList();

        AlbumView last = page.isEmpty() ? null : page.get(page.size() - 1);
        String nextCursor = (hasMore && last != null && last.createdAt() != null)
                ? Cursors.encodeKeyset(last.createdAt(), last.id())
                : null;
        return PagedResponse.of(page, nextCursor);
    }

    private List<Album> selectJourneyCandidates(
            UUID userId, String status, UUID destinationFilter, Keyset after, int maxItems) {
        if (destinationFilter == null) {
            List<Album> batch = albumQueries.findForUser(
                    userId, new AlbumQueryRepository.Filter(status, after), maxItems - 1);
            return batch.size() > maxItems ? batch.subList(0, maxItems) : batch;
        }
        List<Album> matching = new ArrayList<>(maxItems);
        Keyset cursor = after;
        while (matching.size() < maxItems) {
            List<Album> batch = albumQueries.findForUser(
                    userId, new AlbumQueryRepository.Filter(status, cursor), 200);
            if (batch.isEmpty()) {
                break;
            }
            List<UUID> albumIds = batch.stream().map(Album::getId).toList();
            Map<UUID, List<AlbumVisit>> visitsByAlbum = albumVisits
                    .findByIdAlbumIdInOrderByIdAlbumIdAscSortOrderAsc(albumIds).stream()
                    .collect(Collectors.groupingBy(AlbumVisit::getAlbumId));
            Set<UUID> allVisitIds = visitsByAlbum.values().stream()
                    .flatMap(List::stream)
                    .map(AlbumVisit::getVisitId)
                    .collect(Collectors.toSet());
            Map<UUID, VisitRecapContext> visitContexts = visitApi.findVisitContexts(userId, allVisitIds);

            for (Album album : batch) {
                boolean matches = visitsByAlbum.getOrDefault(album.getId(), List.of()).stream()
                        .map(v -> visitContexts.get(v.getVisitId()))
                        .filter(Objects::nonNull)
                        .anyMatch(vc -> destinationFilter.equals(vc.destinationId()));
                if (matches) {
                    matching.add(album);
                    if (matching.size() >= maxItems) {
                        return matching;
                    }
                }
            }
            if (batch.size() < 201) {
                break;
            }
            Album last = batch.get(batch.size() - 1);
            cursor = new Keyset(last.getCreatedAt(), last.getId());
        }
        return matching;
    }

    private List<Recap> selectDestinationRecapCandidates(
            UUID userId, String status, UUID destinationFilter, Keyset after, int maxItems) {
        if (destinationFilter == null) {
            List<Recap> batch = recapQueries.findForUser(
                    userId, new RecapQueryRepository.Filter(Recap.TYPE_JOURNEY, status, after), maxItems - 1);
            return batch.size() > maxItems ? batch.subList(0, maxItems) : batch;
        }
        List<Recap> matching = new ArrayList<>(maxItems);
        Keyset cursor = after;
        while (matching.size() < maxItems) {
            List<Recap> batch = recapQueries.findForUser(
                    userId, new RecapQueryRepository.Filter(Recap.TYPE_JOURNEY, status, cursor), 200);
            if (batch.isEmpty()) {
                break;
            }
            Set<UUID> visitIds = batch.stream()
                    .map(Recap::getVisitId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            Map<UUID, VisitRecapContext> visitContexts = visitApi.findVisitContexts(userId, visitIds);
            for (Recap recap : batch) {
                VisitRecapContext vc = recap.getVisitId() == null ? null : visitContexts.get(recap.getVisitId());
                if (vc != null && destinationFilter.equals(vc.destinationId())) {
                    matching.add(recap);
                    if (matching.size() >= maxItems) {
                        return matching;
                    }
                }
            }
            if (batch.size() < 201) {
                break;
            }
            Recap last = batch.get(batch.size() - 1);
            cursor = new Keyset(last.getCreatedAt(), last.getId());
        }
        return matching;
    }

    @Transactional(readOnly = true)
    public AlbumView getAlbum(UUID userId, UUID albumId) {
        Optional<Album> journeyOpt = albums.findByIdAndUserId(albumId, userId);
        if (journeyOpt.isPresent()) {
            return buildJourneyAlbumViews(userId, List.of(journeyOpt.get())).get(0);
        }
        Optional<Recap> recapOpt = recaps.findByIdAndUserId(albumId, userId)
                .filter(r -> Recap.TYPE_JOURNEY.equals(r.getRecapType()));
        if (recapOpt.isPresent()) {
            return buildDestinationAlbumViews(userId, List.of(recapOpt.get())).get(0);
        }
        throw ApiException.notFound("Album not found.");
    }

    public UpdateAlbumOutcome updateAlbum(UUID userId, UUID albumId, UpdateAlbumRequest request) {
        if (request == null || !request.hasAnyField()) {
            throw ApiException.unprocessable("VALIDATION_ERROR",
                    "At least one editable field must be provided.");
        }

        Optional<Album> albumOpt = albums.findByIdAndUserIdForUpdate(albumId, userId);
        if (albumOpt.isEmpty()) {
            assertNotReadOnlyDestinationAlbum(userId, albumId);
            throw ApiException.notFound("Album not found.");
        }
        Album album = albumOpt.get();

        if (Album.STATUS_PENDING.equals(album.getStatus())
                || Album.STATUS_PROCESSING.equals(album.getStatus())) {
            throw ApiException.conflict("ALBUM_PROCESSING_IN_PROGRESS",
                    "Album cannot be modified while composition is pending or in progress.");
        }

        String newTitle = request.isTitleProvided() ? validateTitle(request.getTitle()) : null;
        String newLayout = request.isLayoutProvided() ? validateLayout(request.getLayout()) : null;

        List<UUID> newPhotoIds = null;
        Map<UUID, AlbumPhotoRef> newPhotosById = Map.of();
        if (request.isPhotoIdsProvided()) {
            newPhotoIds = parseUniqueIdList(request.getPhotoIds(), "photoIds", 50);
            List<AlbumPhotoRef> ownedPhotos = mediaApi.findOwnedAlbumPhotos(userId, newPhotoIds);
            if (ownedPhotos.size() != newPhotoIds.size()) {
                throw ApiException.notFound("Photo not found.");
            }
            newPhotosById = ownedPhotos.stream().collect(Collectors.toMap(AlbumPhotoRef::id, p -> p));
            Set<UUID> albumVisitSet = albumVisits.findByIdAlbumIdOrderBySortOrderAsc(albumId).stream()
                    .map(AlbumVisit::getVisitId)
                    .collect(Collectors.toSet());
            validatePhotosBelongToVisitsAndPrecision(
                    newPhotoIds, newPhotosById, albumVisitSet, album.getLocationPrecision());
        }

        Instant now = Instant.now();
        if (newTitle != null) {
            album.updateTitle(newTitle, now);
        }

        boolean needsRecompose = request.isLayoutProvided() || request.isPhotoIdsProvided();
        if (needsRecompose) {
            if (newPhotoIds != null) {
                albumPhotos.deleteByAlbumId(albumId);
                int order = 0;
                for (UUID photoId : newPhotoIds) {
                    AlbumPhotoRef photo = newPhotosById.get(photoId);
                    albumPhotos.save(new AlbumPhoto(albumId, photoId, photo.visitId(), order++));
                }
            }
            album.requestRecompose(newLayout, now);
            albums.save(album);
            events.publishEvent(new AlbumComposeRequested(albumId, userId));
            return UpdateAlbumOutcome.recomposed(toCreatedView(album));
        }

        albums.save(album);
        return UpdateAlbumOutcome.updated(buildJourneyAlbumViews(userId, List.of(album)).get(0));
    }

    public void deleteAlbum(UUID userId, UUID albumId) {
        Optional<Album> albumOpt = albums.findByIdAndUserIdForUpdate(albumId, userId);
        if (albumOpt.isEmpty()) {
            assertNotReadOnlyDestinationAlbum(userId, albumId);
            throw ApiException.notFound("Album not found.");
        }
        Album album = albumOpt.get();

        // Lock related album_exports rows before deletion so concurrent export workers serialize
        // cleanly and never leave orphaned ZIP/PDF files on S3.
        List<AlbumExport> existingExports = albumExports.findByAlbumIdAndUserIdForUpdate(albumId, userId);
        List<String> derivedAssetUris = existingExports.stream()
                .map(AlbumExport::getExportedAssetUrl)
                .filter(u -> u != null && !u.isBlank())
                .toList();

        // ON DELETE CASCADE cleans up album_visits, album_photos, and album_exports.
        // Original photos in `photos` are never modified or deleted.
        albums.delete(album);
        if (!derivedAssetUris.isEmpty()) {
            events.publishEvent(new AlbumDeleted(albumId, derivedAssetUris));
        }
    }

    private void assertNotReadOnlyDestinationAlbum(UUID userId, UUID albumId) {
        boolean isDestinationAlbum = recaps.findByIdAndUserId(albumId, userId)
                .filter(r -> Recap.TYPE_JOURNEY.equals(r.getRecapType()))
                .isPresent();
        if (isDestinationAlbum) {
            throw ApiException.conflict("ALBUM_READ_ONLY", "DESTINATION albums are read-only.");
        }
    }

    private List<AlbumView> buildJourneyAlbumViews(UUID userId, List<Album> albumRows) {
        if (albumRows.isEmpty()) {
            return List.of();
        }
        List<UUID> albumIds = albumRows.stream().map(Album::getId).toList();
        Map<UUID, List<AlbumVisit>> visitsByAlbum = albumVisits
                .findByIdAlbumIdInOrderByIdAlbumIdAscSortOrderAsc(albumIds).stream()
                .collect(Collectors.groupingBy(AlbumVisit::getAlbumId));
        Map<UUID, List<AlbumPhoto>> photosByAlbum = albumPhotos
                .findByIdAlbumIdInOrderByIdAlbumIdAscSortOrderAsc(albumIds).stream()
                .collect(Collectors.groupingBy(AlbumPhoto::getAlbumId));

        Set<UUID> allVisitIds = visitsByAlbum.values().stream()
                .flatMap(List::stream)
                .map(AlbumVisit::getVisitId)
                .collect(Collectors.toSet());
        Map<UUID, VisitRecapContext> visitContexts = visitApi.findVisitContexts(userId, allVisitIds);

        Set<UUID> allPhotoIds = photosByAlbum.values().stream()
                .flatMap(List::stream)
                .map(AlbumPhoto::getPhotoId)
                .collect(Collectors.toSet());
        Map<UUID, AlbumPhotoRef> photoRefs = mediaApi.findOwnedAlbumPhotos(userId, allPhotoIds).stream()
                .collect(Collectors.toMap(AlbumPhotoRef::id, p -> p));
        Map<UUID, String> thumbUrls = mediaApi.signPhotoThumbnailUrls(userId, allPhotoIds);

        Set<UUID> readyPhotoIds = new HashSet<>();
        for (Album album : albumRows) {
            if (Album.STATUS_READY.equals(album.getStatus())) {
                for (AlbumPhoto entry : photosByAlbum.getOrDefault(album.getId(), List.of())) {
                    readyPhotoIds.add(entry.getPhotoId());
                }
            }
        }
        Map<UUID, String> previewUrls = readyPhotoIds.isEmpty()
                ? Map.of()
                : mediaApi.signPhotoPreviewUrls(userId, readyPhotoIds);

        Set<UUID> destinationIds = new HashSet<>();
        visitContexts.values().stream().map(VisitRecapContext::destinationId).filter(Objects::nonNull)
                .forEach(destinationIds::add);
        photoRefs.values().stream().map(AlbumPhotoRef::destinationId).filter(Objects::nonNull)
                .forEach(destinationIds::add);
        Map<UUID, DestinationRef> destinations = destinationIds.isEmpty()
                ? Map.of()
                : destinationApi.findPublishedDestinations(destinationIds).stream()
                        .collect(Collectors.toMap(DestinationRef::id, d -> d, (a, b) -> a));

        List<AlbumView> views = new ArrayList<>(albumRows.size());
        for (Album album : albumRows) {
            List<UUID> vIds = visitsByAlbum.getOrDefault(album.getId(), List.of()).stream()
                    .map(AlbumVisit::getVisitId)
                    .toList();

            List<AlbumPhoto> orderedAlbumPhotos = photosByAlbum.getOrDefault(album.getId(), List.of());
            List<PhotoSummaryView> summaries = new ArrayList<>(orderedAlbumPhotos.size());
            for (AlbumPhoto entry : orderedAlbumPhotos) {
                AlbumPhotoRef ref = photoRefs.get(entry.getPhotoId());
                if (ref != null) {
                    summaries.add(new PhotoSummaryView(
                            ref.id(),
                            ref.processingStatus(),
                            ref.capturedAt(),
                            thumbUrls.get(ref.id())));
                }
            }

            List<AlbumSectionView> sections = null;
            if (Album.STATUS_READY.equals(album.getStatus())) {
                sections = buildSections(album.getLocationPrecision(), orderedAlbumPhotos, photoRefs,
                        visitContexts, destinations, previewUrls);
            }

            views.add(new AlbumView(
                    album.getId(),
                    Album.KIND_JOURNEY,
                    album.getTitle(),
                    album.getStatus(),
                    album.getLayout(),
                    album.getLocationPrecision(),
                    vIds,
                    summaries,
                    sections,
                    album.getCreatedAt()
            ));
        }
        return views;
    }

    private List<AlbumSectionView> buildSections(
            String albumPrecision,
            List<AlbumPhoto> orderedPhotos,
            Map<UUID, AlbumPhotoRef> photoRefs,
            Map<UUID, VisitRecapContext> visitContexts,
            Map<UUID, DestinationRef> destinations,
            Map<UUID, String> previewUrls) {
        List<AlbumSectionView> sections = new ArrayList<>();
        UUID currentDestId = null;
        boolean hasCurrent = false;
        Instant firstCapturedAt = null;
        List<AlbumSectionPhotoView> currentPhotos = new ArrayList<>();

        for (AlbumPhoto entry : orderedPhotos) {
            AlbumPhotoRef ref = photoRefs.get(entry.getPhotoId());
            String imageUrl = previewUrls.get(entry.getPhotoId());
            if (ref == null || imageUrl == null) {
                continue;
            }
            UUID destId = ref.destinationId();
            if (destId == null) {
                VisitRecapContext vc = visitContexts.get(entry.getVisitId());
                destId = vc != null ? vc.destinationId() : null;
            }

            if (hasCurrent && !Objects.equals(currentDestId, destId)) {
                sections.add(finalizeSection(albumPrecision, currentDestId, destinations, firstCapturedAt, currentPhotos));
                currentPhotos = new ArrayList<>();
                firstCapturedAt = null;
            }
            currentDestId = destId;
            hasCurrent = true;
            if (firstCapturedAt == null || (ref.capturedAt() != null && ref.capturedAt().isBefore(firstCapturedAt))) {
                firstCapturedAt = ref.capturedAt();
            }
            currentPhotos.add(new AlbumSectionPhotoView(ref.id(), imageUrl));
        }

        if (hasCurrent && !currentPhotos.isEmpty()) {
            sections.add(finalizeSection(albumPrecision, currentDestId, destinations, firstCapturedAt, currentPhotos));
        }
        return sections;
    }

    private AlbumSectionView finalizeSection(
            String albumPrecision,
            UUID destinationId,
            Map<UUID, DestinationRef> destinations,
            Instant capturedAt,
            List<AlbumSectionPhotoView> photos) {
        DestinationRef dest = destinationId == null ? null : destinations.get(destinationId);
        String label = locationFormatter.formatDestinationLabel(albumPrecision, dest);
        return new AlbumSectionView(new DestinationNameOnly(label), capturedAt, List.copyOf(photos));
    }

    private List<AlbumView> buildDestinationAlbumViews(UUID userId, List<Recap> recapRows) {
        if (recapRows.isEmpty()) {
            return List.of();
        }
        Set<UUID> visitIds = recapRows.stream()
                .map(Recap::getVisitId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, VisitRecapContext> visitContexts = visitApi.findVisitContexts(userId, visitIds);

        Set<UUID> destinationIds = visitContexts.values().stream()
                .map(VisitRecapContext::destinationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, DestinationRef> destinations = destinationIds.isEmpty()
                ? Map.of()
                : destinationApi.findPublishedDestinations(destinationIds).stream()
                        .collect(Collectors.toMap(DestinationRef::id, d -> d, (a, b) -> a));

        List<UUID> recapIds = recapRows.stream().map(Recap::getId).toList();
        Map<UUID, List<RecapPhoto>> photosByRecap = recapPhotos
                .findByIdRecapIdInOrderByIdRecapIdAscSortOrderAsc(recapIds).stream()
                .collect(Collectors.groupingBy(RecapPhoto::getRecapId));

        Set<UUID> allPhotoIds = photosByRecap.values().stream()
                .flatMap(List::stream)
                .map(RecapPhoto::getPhotoId)
                .collect(Collectors.toSet());
        Map<UUID, AlbumPhotoRef> photoRefs = mediaApi.findOwnedAlbumPhotos(userId, allPhotoIds).stream()
                .collect(Collectors.toMap(AlbumPhotoRef::id, p -> p));
        Map<UUID, String> thumbUrls = mediaApi.signPhotoThumbnailUrls(userId, allPhotoIds);

        List<AlbumView> views = new ArrayList<>(recapRows.size());
        for (Recap recap : recapRows) {
            VisitRecapContext vc = recap.getVisitId() == null ? null : visitContexts.get(recap.getVisitId());
            DestinationRef dest = (vc == null || vc.destinationId() == null) ? null : destinations.get(vc.destinationId());

            List<RecapPhoto> entries = photosByRecap.getOrDefault(recap.getId(), List.of());
            List<PhotoSummaryView> summaries = new ArrayList<>(entries.size());
            List<String> photoPrecisions = new ArrayList<>(entries.size());
            for (RecapPhoto entry : entries) {
                AlbumPhotoRef ref = photoRefs.get(entry.getPhotoId());
                if (ref != null) {
                    summaries.add(new PhotoSummaryView(
                            ref.id(),
                            ref.processingStatus(),
                            ref.capturedAt(),
                            thumbUrls.get(ref.id())));
                    photoPrecisions.add(ref.locationPrecision());
                }
            }

            String effectivePrecision = locationFormatter.strictestAlbumPrecision(photoPrecisions);
            String title;
            if (recap.getTitle() != null && !recap.getTitle().isBlank()) {
                title = recap.getTitle();
            } else {
                String fallbackLabel = locationFormatter.formatDestinationLabel(effectivePrecision, dest);
                title = !fallbackLabel.isBlank() ? fallbackLabel : "Album tự động";
            }
            List<UUID> vIds = recap.getVisitId() != null ? List.of(recap.getVisitId()) : List.of();
            views.add(new AlbumView(
                    recap.getId(),
                    Album.KIND_DESTINATION,
                    title,
                    recap.getStatus(),
                    Album.LAYOUT_TIMELINE,
                    effectivePrecision,
                    vIds,
                    summaries,
                    null,
                    recap.getCreatedAt()
            ));
        }
        return views;
    }

    private static AlbumCreatedView toCreatedView(Album album) {
        return new AlbumCreatedView(
                album.getId(),
                album.getKind(),
                album.getStatus(),
                "/v1/albums/" + album.getId()
        );
    }

    private static String validateTitle(String rawTitle) {
        if (rawTitle == null || rawTitle.trim().isEmpty()) {
            throw ApiException.invalidField("title", "must not be blank");
        }
        String trimmed = rawTitle.trim();
        if (trimmed.length() > 120) {
            throw ApiException.invalidField("title", "must be at most 120 characters");
        }
        return trimmed;
    }

    private static String validateLayout(String layout) {
        if (layout == null || !Album.ALLOWED_LAYOUTS.contains(layout)) {
            throw ApiException.invalidField("layout",
                    "must be one of TIMELINE, BY_DESTINATION, POSTCARD, FILM");
        }
        return layout;
    }

    private static String validateLocationPrecision(String precision) {
        if (precision == null || !Album.ALLOWED_PRECISIONS.contains(precision)) {
            throw ApiException.invalidField("locationPrecision",
                    "must be one of NONE, DESTINATION, DISTRICT");
        }
        return precision;
    }

    private static List<UUID> parseUniqueIdList(List<String> rawIds, String fieldName, int maxItems) {
        if (rawIds == null || rawIds.isEmpty()) {
            throw ApiException.invalidField(fieldName, "must contain at least 1 item");
        }
        if (rawIds.size() > maxItems) {
            throw ApiException.invalidField(fieldName, "must contain at most " + maxItems + " items");
        }
        Set<UUID> unique = new LinkedHashSet<>();
        for (String raw : rawIds) {
            if (raw == null || raw.isBlank()) {
                throw ApiException.invalidField(fieldName, "must not contain null or blank entries");
            }
            unique.add(Ids.parseOrNotFound(raw.trim()));
        }
        return new ArrayList<>(unique);
    }

    private void validatePhotosBelongToVisitsAndPrecision(
            List<UUID> photoIds,
            Map<UUID, AlbumPhotoRef> photosById,
            Set<UUID> allowedVisitIds,
            String albumPrecision) {
        for (UUID photoId : photoIds) {
            AlbumPhotoRef photo = photosById.get(photoId);
            if (photo == null) {
                throw ApiException.notFound("Visit or photo not found.");
            }
            if (!allowedVisitIds.contains(photo.visitId())) {
                throw ApiException.invalidField("photoIds",
                        "Every selected photo must belong to one of the album's visits.");
            }
            if (!"READY".equals(photo.processingStatus()) || !photo.hasDerivedAsset()) {
                throw ApiException.invalidField("photoIds",
                        "All selected photos must be in READY state.");
            }
            if (locationFormatter.exceedsPhotoPrecision(albumPrecision, photo.locationPrecision())) {
                throw ApiException.unprocessable("PRECISION_ESCALATION",
                        "Album locationPrecision must not exceed any selected photo's permitted precision.");
            }
        }
    }
}
