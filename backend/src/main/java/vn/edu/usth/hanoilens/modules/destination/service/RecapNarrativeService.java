package vn.edu.usth.hanoilens.modules.destination.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.LandmarkRef;
import vn.edu.usth.hanoilens.modules.destination.RecapNarrativeApi;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.EvidenceChunkPayload;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.RagAnswerCommand;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.RagAnswerResult;
import vn.edu.usth.hanoilens.modules.destination.repository.KnowledgeRagRepository;
import vn.edu.usth.hanoilens.modules.destination.repository.KnowledgeRagRepository.RetrievedChunk;
import vn.edu.usth.hanoilens.shared.AiProperties;

/**
 * Generates an optional grounded journey story narrative via Model 2 (Historical RAG) for
 * automatic journey recaps, strictly obeying privacy allowlisting (no user IDs or coordinates) and
 * graceful offline fallback (ARCHITECTURE.md §11.3, §14, Task T39).
 */
@Service
@Transactional(readOnly = true)
class RecapNarrativeService implements RecapNarrativeApi {

    private static final Logger log = LoggerFactory.getLogger(RecapNarrativeService.class);
    private static final int MAX_NARRATIVE_CHARS = 1000;

    private final KnowledgeRagRepository ragRepository;
    private final RagInferenceClient ragClient;
    private final DestinationApi destinationApi;
    private final AiProperties aiProps;
    private final boolean ragNarrativeEnabled;

    RecapNarrativeService(
            KnowledgeRagRepository ragRepository,
            RagInferenceClient ragClient,
            DestinationApi destinationApi,
            AiProperties aiProps,
            @Value("${hanoilens.recap.rag-narrative-enabled:true}") boolean ragNarrativeEnabled) {
        this.ragRepository = ragRepository;
        this.ragClient = ragClient;
        this.destinationApi = destinationApi;
        this.aiProps = aiProps;
        this.ragNarrativeEnabled = ragNarrativeEnabled;
    }

    @Override
    public Optional<String> generateJourneyNarrative(NarrativeRequest request) {
        if (!ragNarrativeEnabled || request == null || request.destinationId() == null) {
            return Optional.empty();
        }
        try {
            if (!ragRepository.hasChunksForDestination(request.destinationId())) {
                return Optional.empty();
            }
            Set<UUID> unlocked = request.unlockedLandmarkIds() == null
                    ? Set.of()
                    : new LinkedHashSet<>(request.unlockedLandmarkIds());
            List<String> unlockedNames = resolveUnlockedLandmarkNames(request.destinationId(), unlocked);
            String prompt = buildPrompt(request, unlockedNames);

            List<Double> embedding = ragClient.embedQuestion(prompt);
            List<RetrievedChunk> chunks = ragRepository.findTopChunks(
                    request.destinationId(), null, unlocked, embedding, aiProps.ragTopK());
            if (chunks.isEmpty()) {
                return Optional.empty();
            }

            List<EvidenceChunkPayload> evidence = chunks.stream()
                    .map(c -> new EvidenceChunkPayload(
                            c.id().toString(),
                            request.destinationName(),
                            c.content(),
                            c.sourceTitle(),
                            c.sourceUrl(),
                            c.similarityScore()))
                    .toList();

            RagAnswerResult generated = ragClient.generateAnswer(new RagAnswerCommand(
                    prompt,
                    "vi",
                    request.destinationSlug(),
                    null,
                    evidence));
            if (generated == null || !generated.grounded()
                    || generated.answer() == null || generated.answer().isBlank()) {
                return Optional.empty();
            }
            String trimmed = generated.answer().trim();
            if (trimmed.length() > MAX_NARRATIVE_CHARS) {
                trimmed = trimmed.substring(0, MAX_NARRATIVE_CHARS).trim();
            }
            return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
        } catch (RuntimeException ex) {
            log.warn("Model 2 RAG recap narrative unavailable, using local fallback: destinationId={} exception={}",
                    request.destinationId(), ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private List<String> resolveUnlockedLandmarkNames(UUID destinationId, Set<UUID> unlockedIds) {
        if (unlockedIds.isEmpty()) {
            return List.of();
        }
        return destinationApi.findLandmarksByDestination(destinationId).stream()
                .filter(l -> unlockedIds.contains(l.id()))
                .map(LandmarkRef::name)
                .toList();
    }

    private static String buildPrompt(NarrativeRequest request, List<String> unlockedLandmarkNames) {
        String place = (request.destinationName() == null || request.destinationName().isBlank())
                ? "Hanoi heritage destination"
                : request.destinationName().trim();
        StringBuilder sb = new StringBuilder();
        sb.append("Write a concise historical journey recap for a visit to ").append(place);
        sb.append(" with ").append(Math.max(0, request.photoCount())).append(" photos");
        if (!unlockedLandmarkNames.isEmpty()) {
            sb.append(", highlighting unlocked landmarks: ").append(String.join(", ", unlockedLandmarkNames));
        }
        if (request.activeEventTitles() != null && !request.activeEventTitles().isEmpty()) {
            sb.append(", during cultural events: ").append(String.join(", ", request.activeEventTitles()));
        }
        sb.append(". Stay grounded in the provided historical evidence.");
        return sb.toString();
    }
}
