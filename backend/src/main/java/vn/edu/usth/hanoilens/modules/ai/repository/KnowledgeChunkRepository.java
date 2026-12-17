package vn.edu.usth.hanoilens.modules.ai.repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** pgvector similarity search over knowledge_chunks (cosine distance, HNSW index from V5). */
@Repository
public class KnowledgeChunkRepository {

    public record Chunk(UUID id, UUID landmarkId, String content, String sourceTitle, String sourceUrl,
            double score) {
    }

    private final JdbcTemplate jdbc;

    KnowledgeChunkRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Nearest chunks of one destination: its general material (landmark_id IS NULL) plus the chunks of
     * {@code landmarkIds}. Landmarks not in that set are never returned, so locked content cannot leak.
     *
     * @return best first; {@code score} is cosine similarity (1 - distance)
     */
    public List<Chunk> search(UUID destinationId, Collection<UUID> landmarkIds, float[] embedding, int limit) {
        String vector = toVectorLiteral(embedding);
        String landmarkClause = landmarkIds.isEmpty() ? ""
                : " OR landmark_id IN (" + landmarkIds.stream().map(id -> "?").collect(Collectors.joining(",")) + ")";
        String sql = "SELECT id, landmark_id, content, source_title, source_url, "
                + "1 - (embedding <=> ?::vector) AS score "
                + "FROM knowledge_chunks "
                + "WHERE destination_id = ? AND (landmark_id IS NULL" + landmarkClause + ") "
                + "ORDER BY embedding <=> ?::vector LIMIT ?";

        List<Object> args = new ArrayList<>();
        args.add(vector);
        args.add(destinationId);
        args.addAll(landmarkIds);
        args.add(vector);
        args.add(limit);

        return jdbc.query(sql, (rs, i) -> new Chunk(
                rs.getObject("id", UUID.class),
                rs.getObject("landmark_id", UUID.class),
                rs.getString("content"),
                rs.getString("source_title"),
                rs.getString("source_url"),
                rs.getDouble("score")), args.toArray());
    }

    /** pgvector text form: {@code [0.1,0.2,...]} (Float.toString is locale independent). */
    static String toVectorLiteral(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 9).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }
}
