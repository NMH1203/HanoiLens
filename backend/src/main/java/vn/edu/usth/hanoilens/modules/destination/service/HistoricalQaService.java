package vn.edu.usth.hanoilens.modules.destination.service;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.DestinationRef;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.LandmarkRef;
import vn.edu.usth.hanoilens.modules.destination.VisitProgressLookup;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.CitedSourcePayload;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.EvidenceChunkPayload;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.RagAnswerCommand;
import vn.edu.usth.hanoilens.modules.destination.adapter.RagInferenceClient.RagAnswerResult;
import vn.edu.usth.hanoilens.modules.destination.dto.QaDtos.QaAnswerView;
import vn.edu.usth.hanoilens.modules.destination.dto.QaDtos.QaRequest;
import vn.edu.usth.hanoilens.modules.destination.dto.QaDtos.QaSourceView;
import vn.edu.usth.hanoilens.modules.destination.repository.KnowledgeRagRepository;
import vn.edu.usth.hanoilens.modules.destination.repository.KnowledgeRagRepository.RetrievedChunk;
import vn.edu.usth.hanoilens.shared.AiProperties;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Orchestrates Model 2 Historical RAG Q&A (T36) across heritage-preview and on-site scopes.
 * Guarantees:
 * - Only PUBLISHED destinations are queryable (404 otherwise).
 * - Supplying a locked or foreign {@code landmarkId} fails with {@code 422 LANDMARK_LOCKED}.
 * - Locked landmarks are excluded from pgvector retrieval.
 * - Citations returned by the AI runtime are cross-checked against retrieved chunks.
 * - Exact user coordinates are never read, stored, or sent to the AI runtime.
 */
@Service
public class HistoricalQaService {

    private final DestinationApi destinations;
    private final VisitProgressLookup visitProgress;
    private final KnowledgeRagRepository ragRepository;
    private final RagInferenceClient ragClient;
    private final AiProperties aiProps;

    public HistoricalQaService(
            DestinationApi destinations,
            VisitProgressLookup visitProgress,
            KnowledgeRagRepository ragRepository,
            RagInferenceClient ragClient,
            AiProperties aiProps) {
        this.destinations = destinations;
        this.visitProgress = visitProgress;
        this.ragRepository = ragRepository;
        this.ragClient = ragClient;
        this.aiProps = aiProps;
    }

    @Transactional
    public QaAnswerView ask(UUID userId, QaRequest request) {
        UUID destinationId = Ids.parseOrNotFound(request.destinationId());
        DestinationRef destination = destinations.findPublishedDestination(destinationId)
                .orElseThrow(() -> ApiException.notFound("Destination not found."));

        String cleanedQuestion = request.question().trim();
        if (cleanedQuestion.isEmpty()) {
            throw ApiException.invalidField("question", "Question must not be blank.");
        }

        Set<UUID> unlockedLandmarks = visitProgress.findUnlockedLandmarkIds(userId, destinationId);
        UUID focusedLandmarkId = validateOptionalFocusLandmark(destinationId, request.landmarkId(), unlockedLandmarks);
        String normalizedLocale = normalizeLocale(request.locale());

        List<Double> embedding = ragClient.embedQuestion(cleanedQuestion);
        List<RetrievedChunk> retrieved = ragRepository.findTopChunks(
                destinationId,
                focusedLandmarkId,
                unlockedLandmarks,
                embedding,
                aiProps.ragTopK());

        Map<String, RetrievedChunk> retrievedById = retrieved.stream()
                .collect(Collectors.toMap(c -> c.id().toString(), c -> c, (a, b) -> a, LinkedHashMap::new));

        List<EvidenceChunkPayload> evidencePayload = retrieved.stream()
                .map(c -> new EvidenceChunkPayload(
                        c.id().toString(),
                        destination.name(),
                        c.content(),
                        c.sourceTitle(),
                        c.sourceUrl(),
                        c.similarityScore()))
                .toList();

        RagAnswerResult generated = ragClient.generateAnswer(new RagAnswerCommand(
                cleanedQuestion,
                normalizedLocale,
                destination.slug(),
                focusedLandmarkId == null ? null : focusedLandmarkId.toString(),
                evidencePayload));

        // Defense-in-depth: accept only citations that correspond to retrieved evidence chunks.
        List<UUID> verifiedCitedIds = new ArrayList<>();
        if (generated.citedChunkIds() != null) {
            for (String rawId : generated.citedChunkIds()) {
                if (retrievedById.containsKey(rawId)) {
                    verifiedCitedIds.add(UUID.fromString(rawId));
                }
            }
        }

        Map<String, QaSourceView> dedupedSources = new LinkedHashMap<>();
        if (generated.grounded()) {
            if (generated.sources() != null) {
                for (CitedSourcePayload src : generated.sources()) {
                    RetrievedChunk matchingChunk = retrievedById.get(src.chunkId());
                    if (matchingChunk != null) {
                        String safeUrl = sanitizeHttpUri(matchingChunk.sourceUrl());
                        QaSourceView view = new QaSourceView(matchingChunk.sourceTitle(), safeUrl);
                        dedupedSources.putIfAbsent(view.title() + "|" + safeUrl, view);
                        if (!verifiedCitedIds.contains(matchingChunk.id())) {
                            verifiedCitedIds.add(matchingChunk.id());
                        }
                    }
                }
            }
            for (UUID chunkId : verifiedCitedIds) {
                RetrievedChunk chunk = retrievedById.get(chunkId.toString());
                if (chunk != null) {
                    String safeUrl = sanitizeHttpUri(chunk.sourceUrl());
                    QaSourceView view = new QaSourceView(chunk.sourceTitle(), safeUrl);
                    dedupedSources.putIfAbsent(view.title() + "|" + safeUrl, view);
                }
            }
        }

        Instant now = Instant.now();
        UUID visitId = visitProgress.findLatestVisitId(userId, destinationId).orElse(null);
        ragRepository.saveConversationExchange(
                Ids.newId(),
                Ids.newId(),
                Ids.newId(),
                userId,
                visitId,
                destinationId,
                focusedLandmarkId,
                cleanedQuestion,
                generated.answer(),
                verifiedCitedIds,
                now);

        return new QaAnswerView(
                generated.answer(),
                List.copyOf(dedupedSources.values()),
                true,
                now);
    }

    private UUID validateOptionalFocusLandmark(UUID destinationId, String rawLandmarkId, Set<UUID> unlockedIds) {
        if (rawLandmarkId == null || rawLandmarkId.isBlank()) {
            return null;
        }
        UUID landmarkId;
        try {
            landmarkId = UUID.fromString(rawLandmarkId.trim());
        } catch (IllegalArgumentException ex) {
            throw ApiException.unprocessable("LANDMARK_LOCKED",
                    "The requested landmark is not unlocked for this heritage.");
        }
        LandmarkRef landmark = destinations.findLandmark(landmarkId).orElse(null);
        if (landmark == null || !destinationId.equals(landmark.destinationId()) || !unlockedIds.contains(landmarkId)) {
            throw ApiException.unprocessable("LANDMARK_LOCKED",
                    "The requested landmark must be unlocked at this heritage before asking focused questions.");
        }
        return landmarkId;
    }

    static String normalizeLocale(String rawLocale) {
        if (rawLocale == null || rawLocale.isBlank()) {
            return "vi";
        }
        return rawLocale.trim().toLowerCase(Locale.ROOT).startsWith("en") ? "en" : "vi";
    }

    private static String sanitizeHttpUri(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(rawUrl.trim());
            String scheme = uri.getScheme();
            if (scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    && uri.getHost() != null) {
                return uri.toString();
            }
        } catch (IllegalArgumentException ignored) {
            // Omit malformed URL rather than violating OpenAPI uri format.
        }
        return null;
    }
}
