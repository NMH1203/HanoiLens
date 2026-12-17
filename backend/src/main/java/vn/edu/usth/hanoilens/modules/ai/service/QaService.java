package vn.edu.usth.hanoilens.modules.ai.service;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import vn.edu.usth.hanoilens.modules.ai.adapter.AiRuntimeClient;
import vn.edu.usth.hanoilens.modules.ai.adapter.AiRuntimeClient.Evidence;
import vn.edu.usth.hanoilens.modules.ai.adapter.AiRuntimeClient.GroundedAnswer;
import vn.edu.usth.hanoilens.modules.ai.adapter.AiRuntimeClient.GroundedRequest;
import vn.edu.usth.hanoilens.modules.ai.config.AiRuntimeProperties;
import vn.edu.usth.hanoilens.modules.ai.dto.AiDtos.QaAnswer;
import vn.edu.usth.hanoilens.modules.ai.dto.AiDtos.QaRequest;
import vn.edu.usth.hanoilens.modules.ai.dto.AiDtos.QaSource;
import vn.edu.usth.hanoilens.modules.ai.repository.KnowledgeChunkRepository;
import vn.edu.usth.hanoilens.modules.ai.repository.KnowledgeChunkRepository.Chunk;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Historical Q&A pipeline: authorise scope -> embed question -> pgvector retrieval -> grounded answer.
 * Deliberately not {@code @Transactional}: no database connection is held while waiting for the AI runtime.
 */
@Service
public class QaService {

    private final DestinationApi destinations;
    private final VisitApi visits;
    private final KnowledgeChunkRepository chunks;
    private final AiRuntimeClient runtime;
    private final AiRuntimeProperties props;
    private final AiRateLimiter limiter;

    QaService(DestinationApi destinations, VisitApi visits, KnowledgeChunkRepository chunks, AiRuntimeClient runtime,
            AiRuntimeProperties props, AiRateLimiter limiter) {
        this.destinations = destinations;
        this.visits = visits;
        this.chunks = chunks;
        this.runtime = runtime;
        this.props = props;
        this.limiter = limiter;
    }

    public QaAnswer ask(UUID userId, QaRequest request) {
        limiter.check(userId);

        UUID destinationId = Ids.parseOrNotFound(request.destinationId());
        destinations.findPublishedDestination(destinationId)
                .orElseThrow(() -> ApiException.notFound("Destination not found."));

        // Retrieval scope: the heritage's general material plus landmarks this user has unlocked there.
        Set<UUID> unlocked = visits.findUnlockedLandmarkIds(userId, destinationId);
        UUID focus = null;
        Set<UUID> scope = unlocked;
        if (request.landmarkId() != null && !request.landmarkId().isBlank()) {
            focus = requireUnlockedFocus(request.landmarkId(), destinationId, unlocked);
            scope = Set.of(focus);
        }

        String question = request.question().trim();
        float[] vector = runtime.embed(question);
        List<Chunk> found = chunks.search(destinationId, scope, vector, props.topK());

        List<Evidence> evidence = found.stream()
                .map(c -> new Evidence(c.id().toString(), c.content(), c.sourceTitle(), c.sourceUrl(), c.score()))
                .toList();
        GroundedAnswer answer = runtime.answer(new GroundedRequest(question, runtimeLocale(request.locale()),
                destinationId.toString(), focus == null ? null : focus.toString(), evidence));

        Set<QaSource> sources = new LinkedHashSet<>();
        answer.sources().forEach(s -> sources.add(new QaSource(s.title(), s.url())));
        return new QaAnswer(answer.answer(), List.copyOf(sources), answer.grounded(), Instant.now());
    }

    /** A malformed, unknown, foreign or still-locked landmark is the same {@code 422 LANDMARK_LOCKED}. */
    private UUID requireUnlockedFocus(String raw, UUID destinationId, Set<UUID> unlocked) {
        UUID landmarkId;
        try {
            landmarkId = UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            throw locked();
        }
        boolean inDestination = destinations.findLandmark(landmarkId)
                .filter(l -> l.destinationId().equals(destinationId)).isPresent();
        if (!inDestination || !unlocked.contains(landmarkId)) {
            throw locked();
        }
        return landmarkId;
    }

    private static ApiException locked() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "LANDMARK_LOCKED",
                "This landmark is not unlocked yet.");
    }

    /** The runtime accepts {@code vi} or {@code en}; anything that is not English falls back to Vietnamese. */
    static String runtimeLocale(String locale) {
        return locale != null && locale.toLowerCase(Locale.ROOT).startsWith("en") ? "en" : "vi";
    }
}
