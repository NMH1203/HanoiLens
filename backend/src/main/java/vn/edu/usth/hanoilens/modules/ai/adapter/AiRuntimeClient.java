package vn.edu.usth.hanoilens.modules.ai.adapter;

import java.util.List;

/**
 * Port to the internal AI runtime (FastAPI, {@code /internal/rag/*}). Every failure (runtime down, timeout, bad
 * status, malformed body) surfaces as {@code 503 AI_UNAVAILABLE}; static content stays usable on the client.
 */
public interface AiRuntimeClient {

    /** Embeds the question into the 768-dimensional space of knowledge_chunks.embedding. */
    float[] embed(String text);

    /** Writes an answer using only the supplied evidence; with no usable evidence it returns a refusal. */
    GroundedAnswer answer(GroundedRequest request);

    record Evidence(String chunkId, String content, String sourceTitle, String sourceUrl, double score) {
    }

    /** {@code locale} is the runtime's short form: {@code vi} or {@code en}. */
    record GroundedRequest(String question, String locale, String destinationId, String landmarkId,
            List<Evidence> evidence) {
    }

    record Source(String title, String url) {
    }

    /** {@code grounded} is false for a refusal ("not enough evidence"). */
    record GroundedAnswer(String answer, boolean grounded, List<Source> sources) {
    }
}
