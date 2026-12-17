package vn.edu.usth.hanoilens.modules.destination.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import vn.edu.usth.hanoilens.shared.AiGatewayException;
import vn.edu.usth.hanoilens.shared.AiProperties;

/**
 * HTTP adapter calling {@code POST /internal/rag/embed} and {@code POST /internal/rag/answer}
 * on the FastAPI AI runtime.
 */
@Component
public class HttpRagInferenceClient implements RagInferenceClient {

    private final AiProperties props;
    private final ObjectMapper mapper;
    private final HttpClient httpClient;

    @Autowired
    public HttpRagInferenceClient(AiProperties props, ObjectMapper mapper) {
        this(props, mapper, HttpClient.newBuilder()
                .connectTimeout(props.connectTimeout())
                .build());
    }

    public HttpRagInferenceClient(AiProperties props, ObjectMapper mapper, HttpClient httpClient) {
        this.props = props;
        this.mapper = mapper;
        this.httpClient = httpClient;
    }

    @Override
    public List<Double> embedQuestion(String question) {
        try {
            Map<String, Object> body = Map.of("text", question);
            JsonNode root = postJson("/internal/rag/embed", body);
            JsonNode vecNode = root.get("embedding");
            if (vecNode == null || !vecNode.isArray() || vecNode.size() != EMBEDDING_DIMENSION) {
                throw new AiGatewayException("RAG embedding dimension mismatch.", props.retryAfterSeconds());
            }
            List<Double> vector = new ArrayList<>(EMBEDDING_DIMENSION);
            for (JsonNode item : vecNode) {
                double val = item.asDouble(Double.NaN);
                if (!Double.isFinite(val)) {
                    throw new AiGatewayException("RAG embedding contained non-finite value.", props.retryAfterSeconds());
                }
                vector.add(val);
            }
            return vector;
        } catch (AiGatewayException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new AiGatewayException("RAG embedding unavailable.", props.retryAfterSeconds(), ex);
        }
    }

    @Override
    public RagAnswerResult generateAnswer(RagAnswerCommand command) {
        try {
            List<Map<String, Object>> chunksPayload = new ArrayList<>(command.evidenceChunks().size());
            for (EvidenceChunkPayload chunk : command.evidenceChunks()) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("chunk_id", chunk.chunkId());
                if (chunk.title() != null) {
                    c.put("title", chunk.title());
                }
                c.put("content", chunk.content());
                c.put("source_title", chunk.sourceTitle());
                if (chunk.sourceUrl() != null) {
                    c.put("source_url", chunk.sourceUrl());
                }
                c.put("score", chunk.score());
                chunksPayload.add(c);
            }

            // Strictly allowlisted payload: no user coordinates, no user IDs, no raw device info.
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("question", command.question());
            payload.put("locale", command.normalizedLocale());
            if (command.destinationSlug() != null) {
                payload.put("destination_id", command.destinationSlug());
            }
            if (command.landmarkId() != null) {
                payload.put("landmark_id", command.landmarkId());
            }
            payload.put("evidence_chunks", chunksPayload);

            JsonNode root = postJson("/internal/rag/answer", payload);
            String answer = root.hasNonNull("answer") ? root.get("answer").asText("").trim() : "";
            if (answer.isEmpty()) {
                throw new AiGatewayException("RAG generator returned empty answer.", props.retryAfterSeconds());
            }
            boolean grounded = root.has("grounded") && root.get("grounded").asBoolean(false);

            List<String> citedIds = new ArrayList<>();
            JsonNode citedNode = root.get("cited_chunk_ids");
            if (citedNode != null && citedNode.isArray()) {
                for (JsonNode idNode : citedNode) {
                    String id = idNode.asText("").trim();
                    if (!id.isEmpty()) {
                        citedIds.add(id);
                    }
                }
            }

            List<CitedSourcePayload> sources = new ArrayList<>();
            JsonNode sourcesNode = root.get("sources");
            if (sourcesNode != null && sourcesNode.isArray()) {
                for (JsonNode srcNode : sourcesNode) {
                    String chunkId = srcNode.hasNonNull("chunk_id") ? srcNode.get("chunk_id").asText("").trim() : "";
                    String title = srcNode.hasNonNull("source_title") ? srcNode.get("source_title").asText("").trim() : "";
                    String url = srcNode.hasNonNull("source_url") ? srcNode.get("source_url").asText("").trim() : null;
                    if (url != null && url.isEmpty()) {
                        url = null;
                    }
                    if (!title.isEmpty()) {
                        sources.add(new CitedSourcePayload(chunkId, title, url));
                    }
                }
            }
            return new RagAnswerResult(answer, grounded, citedIds, sources);
        } catch (AiGatewayException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new AiGatewayException("RAG generation unavailable.", props.retryAfterSeconds(), ex);
        }
    }

    private JsonNode postJson(String relativePath, Object payload) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(props.baseUrl() + relativePath))
                    .timeout(props.readTimeout())
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new AiGatewayException("RAG runtime returned non-success status.", props.retryAfterSeconds());
            }
            JsonNode root = mapper.readTree(response.body());
            if (root == null || !root.isObject()) {
                throw new AiGatewayException("RAG runtime returned non-object JSON.", props.retryAfterSeconds());
            }
            return root;
        } catch (AiGatewayException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AiGatewayException("RAG inference interrupted.", props.retryAfterSeconds(), ex);
        } catch (IOException ex) {
            throw new AiGatewayException("RAG inference unreachable.", props.retryAfterSeconds(), ex);
        }
    }
}
