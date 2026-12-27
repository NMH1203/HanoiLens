package vn.edu.usth.hanoilens.modules.recap.service;

import java.text.Collator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumPhoto;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumPhotoRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumRepository;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRecapContext;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Asynchronous {@code JOURNEY} album composer reacting after commit to {@link AlbumComposeRequested}
 * (Task T49). Orders photos according to the selected {@code layout} and transitions
 * {@code PENDING -> PROCESSING -> READY / FAILED}.
 */
@Component
@ConditionalOnProperty(
        prefix = "hanoilens.recap",
        name = "async-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class AlbumComposeListener {

    private static final Logger log = LoggerFactory.getLogger(AlbumComposeListener.class);
    public static final String CODE_COMPOSE_FAILED = "ALBUM_COMPOSE_FAILED";

    private final AlbumRepository albums;
    private final AlbumPhotoRepository albumPhotos;
    private final AlbumStateService stateService;
    private final MediaApi mediaApi;
    private final VisitApi visitApi;
    private final DestinationApi destinationApi;

    public AlbumComposeListener(
            AlbumRepository albums,
            AlbumPhotoRepository albumPhotos,
            AlbumStateService stateService,
            MediaApi mediaApi,
            VisitApi visitApi,
            DestinationApi destinationApi) {
        this.albums = albums;
        this.albumPhotos = albumPhotos;
        this.stateService = stateService;
        this.mediaApi = mediaApi;
        this.visitApi = visitApi;
        this.destinationApi = destinationApi;
    }

    @Async(RecapAsyncConfig.RECAP_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAlbumComposeRequested(AlbumComposeRequested event) {
        if (event == null || event.albumId() == null || event.userId() == null) {
            return;
        }
        composeAlbum(event.albumId(), event.userId());
    }

    @Async(RecapAsyncConfig.RECAP_TASK_EXECUTOR)
    public void composeAlbumAsync(UUID albumId, UUID userId) {
        composeAlbum(albumId, userId);
    }

    public void composeAlbum(UUID albumId, UUID userId) {
        UUID claimToken = Ids.newId();
        if (!stateService.markProcessingIfPending(albumId, claimToken)) {
            return;
        }
        try {
            Optional<Album> albumOpt = albums.findByIdAndUserId(albumId, userId);
            if (albumOpt.isEmpty()) {
                return;
            }
            Album album = albumOpt.get();
            List<AlbumPhoto> entries = albumPhotos.findByIdAlbumIdOrderBySortOrderAsc(albumId);
            if (entries.isEmpty()) {
                stateService.markFailed(albumId, claimToken, "NO_PHOTOS");
                return;
            }

            List<UUID> orderedPhotoIds = computeOrderedPhotoIds(album, entries);
            stateService.markReady(albumId, claimToken, orderedPhotoIds);
        } catch (RuntimeException ex) {
            log.error("Async album composition failed: albumId={} exception={}",
                    albumId, ex.getClass().getSimpleName());
            stateService.markFailed(albumId, claimToken, CODE_COMPOSE_FAILED);
        }
    }

    private List<UUID> computeOrderedPhotoIds(Album album, List<AlbumPhoto> entries) {
        String layout = album.getLayout();
        if (Album.LAYOUT_POSTCARD.equals(layout) || Album.LAYOUT_FILM.equals(layout)) {
            // Preserve the caller's chosen photo order.
            return entries.stream().map(AlbumPhoto::getPhotoId).toList();
        }

        List<UUID> photoIds = entries.stream().map(AlbumPhoto::getPhotoId).toList();
        Map<UUID, AlbumPhotoRef> photoRefs = mediaApi.findOwnedAlbumPhotos(album.getUserId(), photoIds).stream()
                .collect(Collectors.toMap(AlbumPhotoRef::id, p -> p));

        if (Album.LAYOUT_TIMELINE.equals(layout)) {
            List<AlbumPhoto> sorted = new ArrayList<>(entries);
            sorted.sort(Comparator
                    .comparing((AlbumPhoto ap) -> {
                        AlbumPhotoRef ref = photoRefs.get(ap.getPhotoId());
                        return ref != null && ref.capturedAt() != null ? ref.capturedAt() : Instant.EPOCH;
                    })
                    .thenComparing(AlbumPhoto::getPhotoId));
            return sorted.stream().map(AlbumPhoto::getPhotoId).toList();
        }

        // BY_DESTINATION: group by destination name (Vietnamese collation), then capturedAt ASC.
        Set<UUID> visitIds = entries.stream().map(AlbumPhoto::getVisitId).collect(Collectors.toSet());
        Map<UUID, VisitRecapContext> visitContexts = visitApi.findVisitContexts(album.getUserId(), visitIds);

        Set<UUID> destinationIds = new HashSet<>();
        photoRefs.values().stream().map(AlbumPhotoRef::destinationId).filter(Objects::nonNull)
                .forEach(destinationIds::add);
        visitContexts.values().stream().map(VisitRecapContext::destinationId).filter(Objects::nonNull)
                .forEach(destinationIds::add);
        Map<UUID, DestinationRef> destinations = destinationIds.isEmpty()
                ? Map.of()
                : destinationApi.findPublishedDestinations(destinationIds).stream()
                        .collect(Collectors.toMap(DestinationRef::id, d -> d, (a, b) -> a));

        Collator viCollator = Collator.getInstance(Locale.forLanguageTag("vi-VN"));
        viCollator.setStrength(Collator.PRIMARY);

        List<AlbumPhoto> sorted = new ArrayList<>(entries);
        sorted.sort((a, b) -> {
            UUID destA = resolveDestId(a, photoRefs, visitContexts);
            UUID destB = resolveDestId(b, photoRefs, visitContexts);
            String nameA = destA != null && destinations.containsKey(destA) ? destinations.get(destA).name() : "";
            String nameB = destB != null && destinations.containsKey(destB) ? destinations.get(destB).name() : "";
            int byDest = viCollator.compare(nameA, nameB);
            if (byDest != 0) {
                return byDest;
            }
            if (!Objects.equals(destA, destB)) {
                return String.valueOf(destA).compareTo(String.valueOf(destB));
            }
            AlbumPhotoRef refA = photoRefs.get(a.getPhotoId());
            AlbumPhotoRef refB = photoRefs.get(b.getPhotoId());
            Instant capA = refA != null && refA.capturedAt() != null ? refA.capturedAt() : Instant.EPOCH;
            Instant capB = refB != null && refB.capturedAt() != null ? refB.capturedAt() : Instant.EPOCH;
            int byTime = capA.compareTo(capB);
            return byTime != 0 ? byTime : a.getPhotoId().compareTo(b.getPhotoId());
        });
        return sorted.stream().map(AlbumPhoto::getPhotoId).toList();
    }

    private static UUID resolveDestId(
            AlbumPhoto entry,
            Map<UUID, AlbumPhotoRef> photoRefs,
            Map<UUID, VisitRecapContext> visitContexts) {
        AlbumPhotoRef ref = photoRefs.get(entry.getPhotoId());
        if (ref != null && ref.destinationId() != null) {
            return ref.destinationId();
        }
        VisitRecapContext vc = visitContexts.get(entry.getVisitId());
        return vc != null ? vc.destinationId() : null;
    }
}
