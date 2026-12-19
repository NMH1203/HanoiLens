package vn.edu.usth.hanoilens.modules.recap.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.edu.usth.hanoilens.modules.media.MediaApi.VisitPhotoRef;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRecapContext;

/**
 * Composes the automatic journey album photo selection and fallback summary narrative for a
 * completed visit (Task T39, {@code docs/API.md} §9, {@code docs/ARCHITECTURE.md} §11.3):
 * <ul>
 *   <li>Deduplicates visually near-identical shots via 64-bit perceptual dHash (Hamming distance
 *       {@code <= 8}), retaining the sharpest shot per duplicate cluster.</li>
 *   <li>Suppresses temporal burst duplicates ({@code <= 3s} for the same landmark when above
 *       {@link #MAX_AUTO_PHOTOS}), retaining the sharpest shot per burst.</li>
 *   <li>Prioritizes the sharpest representative for each distinct landmark, then picks the
 *       sharpest photo per timeline stratum up to {@link #MAX_AUTO_PHOTOS} in capture order.</li>
 *   <li>Prefers a grounded Model 2 RAG narrative when supplied, falling back deterministically
 *       to a local summary enriched with active cultural events when AI is unavailable (§14).</li>
 * </ul>
 */
@Component
public class RecapComposer {

    public static final int MAX_AUTO_PHOTOS = 12;
    public static final int DUPLICATE_HAMMING_THRESHOLD = 8;
    private static final Duration BURST_DUPLICATE_WINDOW = Duration.ofSeconds(3);

    private static final Comparator<VisitPhotoRef> QUALITY_ORDER = Comparator
            .comparingDouble(RecapComposer::effectiveSharpness).reversed()
            .thenComparing(ref -> ref.landmarkId() != null ? 0 : 1)
            .thenComparing(VisitPhotoRef::capturedAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(VisitPhotoRef::id, Comparator.nullsLast(Comparator.naturalOrder()));

    public record ComposedRecap(String summaryText, List<UUID> selectedPhotoIds) {
    }

    public ComposedRecap compose(
            VisitRecapContext visitContext,
            String destinationName,
            List<VisitPhotoRef> readyPhotos) {
        return compose(visitContext, destinationName, readyPhotos, List.of(), null);
    }

    public ComposedRecap compose(
            VisitRecapContext visitContext,
            String destinationName,
            List<VisitPhotoRef> readyPhotos,
            List<String> activeEventTitles,
            String ragNarrative) {
        List<UUID> selected = selectPhotos(readyPhotos);
        String summary = (ragNarrative != null && !ragNarrative.isBlank())
                ? ragNarrative.trim()
                : buildFallbackSummary(destinationName, visitContext, selected.size(), activeEventTitles);
        return new ComposedRecap(summary, selected);
    }

    /**
     * Selects up to {@link #MAX_AUTO_PHOTOS} sharpest, non-duplicate READY photos while preserving
     * chronological capture order.
     */
    List<UUID> selectPhotos(List<VisitPhotoRef> readyPhotos) {
        if (readyPhotos == null || readyPhotos.isEmpty()) {
            return List.of();
        }

        // Step 1: Visual content near-duplicate clustering (64-bit dHash) — always keep the sharpest shot.
        List<VisitPhotoRef> visuallyUnique = deduplicateByPerceptualHash(readyPhotos);
        if (visuallyUnique.size() <= MAX_AUTO_PHOTOS) {
            return visuallyUnique.stream().map(VisitPhotoRef::id).toList();
        }

        // Step 2: Temporal landmark burst suppression — retain the sharpest shot in each <=3s burst.
        List<VisitPhotoRef> filtered = suppressBurstDuplicates(visuallyUnique);
        if (filtered.size() <= MAX_AUTO_PHOTOS) {
            return filtered.stream().map(VisitPhotoRef::id).toList();
        }

        // Step 3: Pick the sharpest representative photo per distinct landmark.
        Map<UUID, VisitPhotoRef> bestByLandmark = new LinkedHashMap<>();
        for (VisitPhotoRef ref : filtered) {
            if (ref.landmarkId() != null) {
                bestByLandmark.merge(ref.landmarkId(), ref, (a, b) -> QUALITY_ORDER.compare(a, b) <= 0 ? a : b);
            }
        }
        Set<UUID> picked = new LinkedHashSet<>();
        bestByLandmark.values().stream()
                .sorted(QUALITY_ORDER)
                .limit(MAX_AUTO_PHOTOS)
                .forEach(ref -> picked.add(ref.id()));

        // Step 4: Fill remaining slots by picking the sharpest photo from evenly distributed timeline strata.
        int remainingSlots = MAX_AUTO_PHOTOS - picked.size();
        if (remainingSlots > 0) {
            List<VisitPhotoRef> remaining = filtered.stream()
                    .filter(ref -> !picked.contains(ref.id()))
                    .toList();
            if (remaining.size() <= remainingSlots) {
                remaining.forEach(ref -> picked.add(ref.id()));
            } else {
                for (int bucket = 0; bucket < remainingSlots; bucket++) {
                    int startIdx = (int) Math.floor((double) bucket * remaining.size() / remainingSlots);
                    int endIdx = (int) Math.floor((double) (bucket + 1) * remaining.size() / remainingSlots);
                    if (endIdx <= startIdx) {
                        endIdx = Math.min(remaining.size(), startIdx + 1);
                    }
                    VisitPhotoRef bestInBucket = remaining.subList(startIdx, endIdx).stream()
                            .min(QUALITY_ORDER)
                            .orElse(null);
                    if (bestInBucket != null) {
                        picked.add(bestInBucket.id());
                    }
                }
            }
        }

        // Return in original chronological capture order.
        return filtered.stream().map(VisitPhotoRef::id).filter(picked::contains).toList();
    }

    private List<VisitPhotoRef> deduplicateByPerceptualHash(List<VisitPhotoRef> sorted) {
        List<List<VisitPhotoRef>> clusters = new ArrayList<>();
        List<Long> clusterHashes = new ArrayList<>();

        for (VisitPhotoRef candidate : sorted) {
            Long hash = parseHexHash(candidate.perceptualHash());
            int matchedCluster = -1;
            if (hash != null) {
                for (int i = 0; i < clusters.size(); i++) {
                    Long repHash = clusterHashes.get(i);
                    if (repHash != null && Long.bitCount(repHash ^ hash) <= DUPLICATE_HAMMING_THRESHOLD) {
                        matchedCluster = i;
                        break;
                    }
                }
            }
            if (matchedCluster >= 0) {
                clusters.get(matchedCluster).add(candidate);
            } else {
                List<VisitPhotoRef> cluster = new ArrayList<>();
                cluster.add(candidate);
                clusters.add(cluster);
                clusterHashes.add(hash);
            }
        }

        Set<UUID> winners = new LinkedHashSet<>();
        for (List<VisitPhotoRef> cluster : clusters) {
            VisitPhotoRef best = cluster.stream().min(QUALITY_ORDER).orElse(cluster.get(0));
            winners.add(best.id());
        }
        return sorted.stream().filter(ref -> winners.contains(ref.id())).toList();
    }

    private List<VisitPhotoRef> suppressBurstDuplicates(List<VisitPhotoRef> sorted) {
        List<VisitPhotoRef> deduped = new ArrayList<>(sorted.size());
        List<VisitPhotoRef> currentBurst = new ArrayList<>();
        VisitPhotoRef burstAnchor = null;

        for (VisitPhotoRef current : sorted) {
            if (burstAnchor != null && isBurstDuplicate(burstAnchor, current)) {
                currentBurst.add(current);
                burstAnchor = current;
            } else {
                if (!currentBurst.isEmpty()) {
                    deduped.add(currentBurst.stream().min(QUALITY_ORDER).orElse(currentBurst.get(0)));
                    currentBurst.clear();
                }
                currentBurst.add(current);
                burstAnchor = current;
            }
        }
        if (!currentBurst.isEmpty()) {
            deduped.add(currentBurst.stream().min(QUALITY_ORDER).orElse(currentBurst.get(0)));
        }
        return deduped;
    }

    private boolean isBurstDuplicate(VisitPhotoRef prev, VisitPhotoRef curr) {
        Instant a = prev.capturedAt();
        Instant b = curr.capturedAt();
        if (a == null || b == null) {
            return false;
        }
        boolean sameLandmark = prev.landmarkId() != null && prev.landmarkId().equals(curr.landmarkId());
        return sameLandmark && Duration.between(a, b).abs().compareTo(BURST_DUPLICATE_WINDOW) <= 0;
    }

    static Long parseHexHash(String perceptualHash) {
        if (perceptualHash == null || perceptualHash.length() != 16) {
            return null;
        }
        try {
            return Long.parseUnsignedLong(perceptualHash, 16);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static double effectiveSharpness(VisitPhotoRef ref) {
        Double score = ref.sharpnessScore();
        return (score == null || !Double.isFinite(score)) ? -1.0 : score;
    }

    private String buildFallbackSummary(
            String destinationName,
            VisitRecapContext visitContext,
            int photoCount,
            List<String> activeEventTitles) {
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
        if (activeEventTitles != null && !activeEventTitles.isEmpty()) {
            List<String> cleanTitles = activeEventTitles.stream()
                    .filter(t -> t != null && !t.isBlank())
                    .map(String::trim)
                    .distinct()
                    .limit(3)
                    .toList();
            if (!cleanTitles.isEmpty()) {
                sb.append(" during ").append(String.join(", ", cleanTitles));
            }
        }
        sb.append('.');

        if (visitContext != null && visitContext.endNote() != null && !visitContext.endNote().isBlank()) {
            sb.append(' ').append(visitContext.endNote().trim());
        }
        return sb.toString();
    }
}
