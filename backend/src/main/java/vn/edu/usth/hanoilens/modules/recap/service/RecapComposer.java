package vn.edu.usth.hanoilens.modules.recap.service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.edu.usth.hanoilens.modules.media.MediaApi.VisitPhotoRef;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRecapContext;

/**
 * Composes the deterministic auto journey album selection and summary narrative for a completed
 * visit (Task T39). Pure local composition ensures no external dependency can fail a visit end.
 */
@Component
public class RecapComposer {

    public static final int MAX_AUTO_PHOTOS = 12;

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
     * Selects up to {@link #MAX_AUTO_PHOTOS} READY photos evenly distributed across capture order
     * so highlights from the start, middle, and end of the visit are represented.
     */
    List<UUID> selectPhotos(List<VisitPhotoRef> readyPhotos) {
        if (readyPhotos == null || readyPhotos.isEmpty()) {
            return List.of();
        }
        int total = readyPhotos.size();
        if (total <= MAX_AUTO_PHOTOS) {
            return readyPhotos.stream().map(VisitPhotoRef::id).toList();
        }
        List<UUID> picked = new ArrayList<>(MAX_AUTO_PHOTOS);
        for (int i = 0; i < MAX_AUTO_PHOTOS; i++) {
            int idx = (int) Math.round((double) i * (total - 1) / (MAX_AUTO_PHOTOS - 1));
            UUID candidate = readyPhotos.get(idx).id();
            if (!picked.contains(candidate)) {
                picked.add(candidate);
            }
        }
        return picked;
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
