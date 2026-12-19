package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.edu.usth.hanoilens.modules.media.MediaApi.VisitPhotoRef;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRecapContext;

/**
 * Composes the deterministic auto journey album selection and summary narrative for a completed
 * visit (Task T39).
 *
 * <p>Photo selection suppresses burst near-duplicates (shots captured within {@code 3s} for the
 * same landmark context when above {@link #MAX_AUTO_PHOTOS}), prioritizes landmark coverage, and
 * distributes selections across the visit timeline. Pixel-level sharpness scoring, cultural event
 * enrichment, and optional Model 2 narrative generation remain decoupled post-MVP enhancements so
 * visit completion and recap availability never depend on external AI runtime uptime
 * ({@code docs/ARCHITECTURE.md} §14).
 */
@Component
public class RecapComposer {

    public static final int MAX_AUTO_PHOTOS = 12;
    private static final Duration BURST_DUPLICATE_WINDOW = Duration.ofSeconds(3);

    public record ComposedRecap(String summaryText, List<UUID> selectedPhotoIds) {
    }

    public ComposedRecap compose(
            VisitRecapContext visitContext,
            String destinationName,
            List<VisitPhotoRef> readyPhotos) {
        List<UUID> selected = selectPhotos(readyPhotos);
        String summary = buildSummary(destinationName, visitContext, selected.size());
        return new ComposedRecap(summary, selected);
    }

    /**
     * Selects up to {@link #MAX_AUTO_PHOTOS} READY photos: suppresses near-simultaneous burst
     * shots when above the cap, prioritizes distinct landmarks, and spreads remaining picks evenly
     * across capture order.
     */
    List<UUID> selectPhotos(List<VisitPhotoRef> readyPhotos) {
        if (readyPhotos == null || readyPhotos.isEmpty()) {
            return List.of();
        }
        if (readyPhotos.size() <= MAX_AUTO_PHOTOS) {
            return readyPhotos.stream().map(VisitPhotoRef::id).toList();
        }

        List<VisitPhotoRef> filtered = suppressBurstDuplicates(readyPhotos);
        if (filtered.size() <= MAX_AUTO_PHOTOS) {
            return filtered.stream().map(VisitPhotoRef::id).toList();
        }

        // First pick one representative photo per distinct landmark, then spread evenly across timeline.
        Set<UUID> picked = new LinkedHashSet<>();
        Set<UUID> coveredLandmarks = new LinkedHashSet<>();
        for (VisitPhotoRef ref : filtered) {
            if (picked.size() >= MAX_AUTO_PHOTOS) {
                break;
            }
            if (ref.landmarkId() != null && coveredLandmarks.add(ref.landmarkId())) {
                picked.add(ref.id());
            }
        }
        int total = filtered.size();
        for (int i = 0; i < MAX_AUTO_PHOTOS && picked.size() < MAX_AUTO_PHOTOS; i++) {
            int idx = (int) Math.round((double) i * (total - 1) / (MAX_AUTO_PHOTOS - 1));
            picked.add(filtered.get(idx).id());
        }
        return new ArrayList<>(picked);
    }

    private List<VisitPhotoRef> suppressBurstDuplicates(List<VisitPhotoRef> sorted) {
        List<VisitPhotoRef> deduped = new ArrayList<>(sorted.size());
        VisitPhotoRef last = null;
        for (VisitPhotoRef current : sorted) {
            if (last != null && isBurstDuplicate(last, current)) {
                continue;
            }
            deduped.add(current);
            last = current;
        }
        return deduped;
    }

    private boolean isBurstDuplicate(VisitPhotoRef prev, VisitPhotoRef curr) {
        Instant a = prev.capturedAt();
        Instant b = curr.capturedAt();
        if (a == null || b == null) {
            return false;
        }
        boolean sameLandmark = (prev.landmarkId() == null && curr.landmarkId() == null)
                || (prev.landmarkId() != null && prev.landmarkId().equals(curr.landmarkId()));
        return sameLandmark && Duration.between(a, b).abs().compareTo(BURST_DUPLICATE_WINDOW) <= 0;
    }

    private String buildSummary(String destinationName, VisitRecapContext visitContext, int photoCount) {
        String place = (destinationName == null || destinationName.isBlank())
                ? "Hanoi heritage site"
                : destinationName.trim();
        int landmarks = visitContext != null && visitContext.unlockedLandmarkIds() != null
                ? visitContext.unlockedLandmarkIds().size()
                : 0;

        StringBuilder sb = new StringBuilder();
        sb.append("Journey recap at ").append(place).append(": ");
        sb.append(photoCount).append(photoCount == 1 ? " photo" : " photos");
        if (landmarks > 0) {
            sb.append(" and ").append(landmarks)
                    .append(landmarks == 1 ? " unlocked landmark" : " unlocked landmarks");
        }
        sb.append('.');

        if (visitContext != null && visitContext.endNote() != null && !visitContext.endNote().isBlank()) {
            sb.append(' ').append(visitContext.endNote().trim());
        }
        return sb.toString();
    }
}
