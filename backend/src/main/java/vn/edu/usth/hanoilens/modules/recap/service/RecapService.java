package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.DestinationRef;
import vn.edu.usth.hanoilens.modules.media.MediaApi;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.DestinationBrief;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.RecapPhotoView;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.RecapView;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.UpdateRecapRequest;
import vn.edu.usth.hanoilens.modules.recap.entity.Recap;
import vn.edu.usth.hanoilens.modules.recap.entity.RecapPhoto;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapPhotoRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapQueryRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapRepository;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRecapContext;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Cursors;
import vn.edu.usth.hanoilens.shared.PagedResponse;

/**
 * Private recap read, metadata update, and asynchronous regeneration service (Task T39).
 * Every operation is strictly scoped by the authenticated {@code userId} (BOLA protection).
 */
@Service
@Transactional
public class RecapService {

    public static final String API_TYPE_DESTINATION = "DESTINATION";
    public static final String API_TYPE_MONTHLY = "MONTHLY";

    private static final Set<String> VALID_STATUSES = Set.of(
            Recap.STATUS_PENDING,
            Recap.STATUS_PROCESSING,
            Recap.STATUS_READY,
            Recap.STATUS_FAILED
    );

    private final RecapRepository recaps;
    private final RecapQueryRepository recapQueries;
    private final RecapPhotoRepository recapPhotos;
    private final VisitApi visitApi;
    private final DestinationApi destinationApi;
    private final MediaApi mediaApi;
    private final ApplicationEventPublisher events;

    public RecapService(
            RecapRepository recaps,
            RecapQueryRepository recapQueries,
            RecapPhotoRepository recapPhotos,
            VisitApi visitApi,
            DestinationApi destinationApi,
            MediaApi mediaApi,
            ApplicationEventPublisher events) {
        this.recaps = recaps;
        this.recapQueries = recapQueries;
        this.recapPhotos = recapPhotos;
        this.visitApi = visitApi;
        this.destinationApi = destinationApi;
        this.mediaApi = mediaApi;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public PagedResponse<RecapView> listRecaps(
            UUID userId, String apiType, String status, String cursor, Integer requestedLimit) {
        int limit = Cursors.limit(requestedLimit);
        String dbType = mapApiTypeToDb(apiType);
        if (status != null && !VALID_STATUSES.contains(status)) {
            throw ApiException.badRequest("INVALID_STATUS",
                    "status must be PENDING, PROCESSING, READY or FAILED.");
        }

        List<Recap> rows = recapQueries.findForUser(
                userId, new RecapQueryRepository.Filter(dbType, status, Cursors.decodeKeyset(cursor)), limit);
        boolean hasMore = rows.size() > limit;
        List<Recap> page = hasMore ? rows.subList(0, limit) : rows;

        List<RecapView> views = toViews(userId, page);
        Recap last = page.isEmpty() ? null : page.get(page.size() - 1);
        String nextCursor = (hasMore && last != null)
                ? Cursors.encodeKeyset(last.getCreatedAt(), last.getId())
                : null;
        return PagedResponse.of(views, nextCursor);
    }

    @Transactional(readOnly = true)
    public RecapView getRecap(UUID userId, UUID recapId) {
        Recap recap = recaps.findByIdAndUserId(recapId, userId)
                .orElseThrow(() -> ApiException.notFound("Recap not found."));
        return toViews(userId, List.of(recap)).get(0);
    }

    public RecapView updateRecap(UUID userId, UUID recapId, UpdateRecapRequest request) {
        Recap recap = recaps.findByIdAndUserIdForUpdate(recapId, userId)
                .orElseThrow(() -> ApiException.notFound("Recap not found."));

        if (Recap.STATUS_PENDING.equals(recap.getStatus())
                || Recap.STATUS_PROCESSING.equals(recap.getStatus())) {
            throw ApiException.conflict("RECAP_GENERATION_IN_PROGRESS",
                    "Recap cannot be modified while generation is pending or in progress.");
        }

        if (request == null || !request.hasAnyField()) {
            throw ApiException.unprocessable("VALIDATION_ERROR",
                    "At least one editable field must be provided.");
        }

        if (request.isTitleProvided()) {
            String title = request.getTitle();
            recap.updateTitle(title == null ? null : title.trim());
        }

        if (request.isNoteProvided()) {
            String note = request.getNote();
            recap.updateNote(note == null ? null : note.trim());
        }

        if (request.isPhotoIdsProvided()) {
            List<UUID> requestedIds = request.getPhotoIds();
            if (requestedIds == null) {
                throw ApiException.invalidField("photoIds", "must not be null");
            }
            Set<UUID> deduplicated = new LinkedHashSet<>();
            for (UUID id : requestedIds) {
                if (id == null) {
                    throw ApiException.invalidField("photoIds", "must not contain null entries");
                }
                deduplicated.add(id);
            }
            if (!mediaApi.allOwnedByUser(userId, deduplicated)) {
                // BOLA: another user's photo is indistinguishable from a missing one (404).
                throw ApiException.notFound("Photo not found.");
            }
            if (!mediaApi.allReadyForRecap(userId, recap.getVisitId(), deduplicated)) {
                throw ApiException.invalidField("photoIds",
                        "All selected photos must be READY and belong to this visit.");
            }
            recapPhotos.deleteByRecapId(recap.getId());
            int order = 1;
            for (UUID photoId : deduplicated) {
                recapPhotos.save(new RecapPhoto(recap.getId(), photoId, order++));
            }
        }

        recap.markUserEdited();
        recaps.save(recap);
        return toViews(userId, List.of(recap)).get(0);
    }

    public RecapView regenerateRecap(UUID userId, UUID recapId) {
        Recap recap = recaps.findByIdAndUserId(recapId, userId)
                .orElseThrow(() -> ApiException.notFound("Recap not found."));
        if (!Recap.TYPE_JOURNEY.equals(recap.getRecapType()) || recap.getVisitId() == null) {
            throw ApiException.conflict("RECAP_REGENERATE_UNSUPPORTED",
                    "Only destination journey recaps can be regenerated.");
        }
        if (Recap.STATUS_PROCESSING.equals(recap.getStatus())) {
            throw ApiException.conflict("RECAP_ALREADY_PROCESSING",
                    "Recap regeneration is already in progress.");
        }
        int updated = recaps.resetToPendingIfNotProcessing(
                recap.getId(), userId, Recap.STATUS_PENDING, Recap.STATUS_PROCESSING);
        if (updated == 0) {
            throw ApiException.conflict("RECAP_ALREADY_PROCESSING",
                    "Recap regeneration is already in progress.");
        }

        events.publishEvent(new RecapRegenerateRequested(userId, recap.getVisitId(), recap.getId()));
        Recap reloaded = recaps.findByIdAndUserId(recapId, userId)
                .orElseThrow(() -> ApiException.notFound("Recap not found."));
        return toViews(userId, List.of(reloaded)).get(0);
    }

    private List<RecapView> toViews(UUID userId, List<Recap> recapList) {
        if (recapList.isEmpty()) {
            return List.of();
        }

        Set<UUID> visitIds = recapList.stream()
                .map(Recap::getVisitId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, VisitRecapContext> visitContexts = visitApi.findVisitContexts(userId, visitIds);

        Set<UUID> destinationIds = visitContexts.values().stream()
                .map(VisitRecapContext::destinationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, DestinationRef> destinationsById = destinationIds.isEmpty()
                ? Map.of()
                : destinationApi.findPublishedDestinations(destinationIds).stream()
                        .collect(Collectors.toMap(DestinationRef::id, d -> d, (a, b) -> a));

        List<UUID> recapIds = recapList.stream().map(Recap::getId).toList();
        List<RecapPhoto> allRecapPhotos = recapPhotos.findByIdRecapIdInOrderByIdRecapIdAscSortOrderAsc(recapIds);
        Map<UUID, List<RecapPhoto>> photosByRecap = allRecapPhotos.stream()
                .collect(Collectors.groupingBy(RecapPhoto::getRecapId));

        Set<UUID> allPhotoIds = allRecapPhotos.stream()
                .map(RecapPhoto::getPhotoId)
                .collect(Collectors.toSet());
        Map<UUID, String> signedUrlsByPhotoId = mediaApi.signPhotoPreviewUrls(userId, allPhotoIds);

        List<RecapView> views = new ArrayList<>(recapList.size());
        for (Recap recap : recapList) {
            VisitRecapContext visit = recap.getVisitId() == null ? null : visitContexts.get(recap.getVisitId());
            DestinationBrief destBrief = null;
            Instant periodStart = null;
            Instant periodEnd = null;
            if (visit != null) {
                DestinationRef destRef = destinationsById.get(visit.destinationId());
                if (destRef != null) {
                    destBrief = new DestinationBrief(destRef.id(), destRef.name());
                }
                periodStart = visit.startedAt();
                periodEnd = visit.endedAt();
            } else if (recap.getMonthlyPeriod() != null) {
                periodStart = recap.getMonthlyPeriod().atStartOfDay(ZoneOffset.UTC).toInstant();
                periodEnd = recap.getMonthlyPeriod().plusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant();
            }

            List<RecapPhoto> entries = photosByRecap.getOrDefault(recap.getId(), List.of());
            List<RecapPhotoView> photoViews = new ArrayList<>();
            int position = 1;
            for (RecapPhoto entry : entries) {
                String signedUrl = signedUrlsByPhotoId.get(entry.getPhotoId());
                if (signedUrl != null) {
                    photoViews.add(new RecapPhotoView(entry.getPhotoId(), position++, signedUrl));
                }
            }

            views.add(new RecapView(
                    recap.getId(),
                    mapDbTypeToApi(recap.getRecapType()),
                    recap.getStatus(),
                    recap.getTitle(),
                    recap.getNote(),
                    Recap.STATUS_FAILED.equals(recap.getStatus()) ? recap.getErrorCode() : null,
                    destBrief,
                    periodStart,
                    periodEnd,
                    recap.getSummaryText(),
                    photoViews.size(),
                    photoViews,
                    recap.getCreatedAt(),
                    recap.getGeneratedAt()
            ));
        }
        return views;
    }

    static String mapDbTypeToApi(String dbType) {
        if (Recap.TYPE_JOURNEY.equals(dbType)) {
            return API_TYPE_DESTINATION;
        }
        return dbType;
    }

    static String mapApiTypeToDb(String apiType) {
        if (apiType == null) {
            return null;
        }
        if (API_TYPE_DESTINATION.equals(apiType)) {
            return Recap.TYPE_JOURNEY;
        }
        if (API_TYPE_MONTHLY.equals(apiType)) {
            return Recap.TYPE_MONTHLY;
        }
        throw ApiException.badRequest("INVALID_RECAP_TYPE", "type must be DESTINATION or MONTHLY.");
    }
}
