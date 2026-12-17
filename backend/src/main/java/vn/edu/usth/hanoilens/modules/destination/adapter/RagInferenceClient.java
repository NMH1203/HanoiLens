package vn.edu.usth.hanoilens.modules.destination.adapter;

import java.util.List;

/**
 * Outbound port to the internal FastAPI Historical RAG runtime (Model 2, T35/T36).
 * Privacy contract: transmits only the question text, normalized locale, destination/landmark identifiers,
 * and retrieved historical evidence chunks — never user coordinates, user IDs, or device metadata.
 */
public interface RagInferenceClient {

    int EMBEDDING_DIMENSION = 768;

    record EvidenceChunkPayload(
            String chunkId,
            String title,
            String content,
            String sourceTitle,
            String sourceUrl,
            double score) {
    }

    record RagAnswerCommand(
            String question,
            String normalizedLocale,
            String destinationSlug,
            String landmarkId,
            List<EvidenceChunkPayload> evidenceChunks) {
    }

    record CitedSourcePayload(
            String chunkId,
            String sourceTitle,
            String sourceUrl) {
    }

    record RagAnswerResult(
            String answer,
            boolean grounded,
            List<String> citedChunkIds,
            List<CitedSourcePayload> sources) {
    }

    List<Double> embedQuestion(String question);

    RagAnswerResult generateAnswer(RagAnswerCommand command);
}
