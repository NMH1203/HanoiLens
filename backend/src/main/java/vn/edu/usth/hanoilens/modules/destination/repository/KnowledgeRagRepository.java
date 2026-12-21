package vn.edu.usth.hanoilens.modules.destination.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * pgvector cosine-distance retrieval over {@code knowledge_chunks} and persistence for
 * {@code qa_conversations} / {@code qa_messages} (V5, V11).
 */
@Repository
public class KnowledgeRagRepository {

    public record RetrievedChunk(
            UUID id,
            UUID destinationId,
            UUID landmarkId,
            String content,
            String sourceTitle,
            String sourceUrl,
            double similarityScore) {
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public KnowledgeRagRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** Fast existence check so recap generation skips external embedding calls when no chunks exist. */
    public boolean hasChunksForDestination(UUID destinationId) {
        if (destinationId == null) {
            return false;
        }
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM knowledge_chunks WHERE destination_id = ?)",
                Boolean.class,
                destinationId);
        return Boolean.TRUE.equals(exists);
    }

    /**
     * Retrieves top-K historical chunks scoped strictly to:
     * <ul>
     *   <li>Focused landmark + heritage general chunks when {@code focusedLandmarkId} is present.</li>
     *   <li>Heritage general chunks + all unlocked landmarks when on-site ({@code unlockedLandmarkIds} non-empty).</li>
     *   <li>Heritage general chunks only ({@code landmark_id IS NULL}) in preview scope.</li>
     * </ul>
     * Locked landmarks are never returned.
     */
    public List<RetrievedChunk> findTopChunks(
            UUID destinationId,
            UUID focusedLandmarkId,
            Set<UUID> unlockedLandmarkIds,
            List<Double> queryVector,
            int limit) {
        String vectorLiteral = toPgVectorLiteral(queryVector);
        List<Object> params = new ArrayList<>();
        params.add(vectorLiteral);
        params.add(destinationId);

        String landmarkClause;
        if (focusedLandmarkId != null) {
            landmarkClause = "AND (landmark_id = ? OR landmark_id IS NULL)";
            params.add(focusedLandmarkId);
        } else if (unlockedLandmarkIds != null && !unlockedLandmarkIds.isEmpty()) {
            String placeholders = unlockedLandmarkIds.stream().map(id -> "?").collect(Collectors.joining(","));
            landmarkClause = "AND (landmark_id IS NULL OR landmark_id IN (" + placeholders + "))";
            params.addAll(unlockedLandmarkIds);
        } else {
            landmarkClause = "AND landmark_id IS NULL";
        }

        params.add(vectorLiteral);
        params.add(Math.max(1, limit));

        String sql = """
                SELECT id, destination_id, landmark_id, content, source_title, source_url,
                       1.0 - (embedding <=> CAST(? AS vector)) AS score
                  FROM knowledge_chunks
                 WHERE destination_id = ?
                   """ + landmarkClause + """

                 ORDER BY embedding <=> CAST(? AS vector), id
                 LIMIT ?
                """;

        return jdbc.query(sql, (rs, i) -> new RetrievedChunk(
                rs.getObject("id", UUID.class),
                rs.getObject("destination_id", UUID.class),
                rs.getObject("landmark_id", UUID.class),
                rs.getString("content"),
                rs.getString("source_title"),
                rs.getString("source_url"),
                clampScore(rs.getDouble("score"))),
                params.toArray());
    }

    public void saveConversationExchange(
            UUID conversationId,
            UUID userMessageId,
            UUID assistantMessageId,
            UUID userId,
            UUID visitId,
            UUID destinationId,
            UUID landmarkId,
            String question,
            String answer,
            List<UUID> citedChunkIds,
            Instant timestamp) {
        String title = question.length() <= 200 ? question : question.substring(0, 200);
        Timestamp ts = Timestamp.from(timestamp);

        jdbc.update("""
                INSERT INTO qa_conversations (id, user_id, visit_id, destination_id, landmark_id, title, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                conversationId, userId, visitId, destinationId, landmarkId, title, ts);

        jdbc.update("""
                INSERT INTO qa_messages (id, conversation_id, role, content, cited_chunk_ids, created_at)
                VALUES (?, ?, 'USER', ?, NULL, ?)
                """,
                userMessageId, conversationId, question, ts);

        String citedJson;
        try {
            List<String> stringIds = citedChunkIds == null
                    ? List.of()
                    : citedChunkIds.stream().map(UUID::toString).toList();
            citedJson = mapper.writeValueAsString(stringIds);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize cited_chunk_ids", ex);
        }

        jdbc.update("""
                INSERT INTO qa_messages (id, conversation_id, role, content, cited_chunk_ids, created_at)
                VALUES (?, ?, 'ASSISTANT', ?, CAST(? AS jsonb), ?)
                """,
                assistantMessageId, conversationId, answer, citedJson, Timestamp.from(timestamp.plusMillis(1)));
    }

    static String toPgVectorLiteral(List<Double> vector) {
        StringBuilder sb = new StringBuilder(vector.size() * 10 + 2);
        sb.append('[');
        for (int i = 0; i < vector.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            double val = vector.get(i);
            if (!Double.isFinite(val)) {
                throw new IllegalArgumentException("Embedding contains non-finite number.");
            }
            sb.append(String.format(Locale.ROOT, "%.6f", val));
        }
        sb.append(']');
        return sb.toString();
    }

    private static double clampScore(double score) {
        if (!Double.isFinite(score)) {
            return 0.0;
        }
        return Math.max(-1.0, Math.min(1.0, score));
    }
}
