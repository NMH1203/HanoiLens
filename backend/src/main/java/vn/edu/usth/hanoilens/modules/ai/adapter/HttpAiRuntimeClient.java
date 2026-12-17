package vn.edu.usth.hanoilens.modules.ai.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.edu.usth.hanoilens.modules.ai.config.AiRuntimeProperties;
import vn.edu.usth.hanoilens.shared.ApiException;

/**
 * Plain JDK HTTP client to the AI runtime: fixed configured base URL, no redirects, connect + request timeouts.
 * Questions and answers are never logged (only the path and the HTTP status).
 */
@Component
class HttpAiRuntimeClient implements AiRuntimeClient {

    static final int EMBEDDING_DIMENSION = 768;
    private static final Logger log = LoggerFactory.getLogger(HttpAiRuntimeClient.class);

    private final AiRuntimeProperties props;
    private final ObjectMapper json;
    private final HttpClient http;
    private final String baseUrl;

    HttpAiRuntimeClient(AiRuntimeProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
        this.baseUrl = props.baseUrl().endsWith("/")
                ? props.baseUrl().substring(0, props.baseUrl().length() - 1) : props.baseUrl();
        this.http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(props.connectTimeoutSeconds()))
                .build();
    }

    @Override
    public float[] embed(String text) {
        ObjectNode body = json.createObjectNode().put("text", text);
        JsonNode vector = post("/internal/rag/embed", body).path("embedding");
        if (!vector.isArray() || vector.size() != EMBEDDING_DIMENSION) {
            log.warn("AI runtime returned an embedding of unexpected shape");
            throw unavailable();
        }
        float[] out = new float[vector.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = (float) vector.get(i).asDouble();
        }
        return out;
    }

    @Override
    public GroundedAnswer answer(GroundedRequest request) {
        ObjectNode body = json.createObjectNode()
                .put("question", request.question())
                .put("locale", request.locale());
        if (request.destinationId() != null) {
            body.put("destination_id", request.destinationId());
        }
        if (request.landmarkId() != null) {
            body.put("landmark_id", request.landmarkId());
        }
        ArrayNode chunks = body.putArray("evidence_chunks");
        for (Evidence e : request.evidence()) {
            ObjectNode chunk = chunks.addObject()
                    .put("chunk_id", e.chunkId())
                    .put("content", e.content())
                    .put("source_title", e.sourceTitle())
                    .put("score", e.score());
            if (e.sourceUrl() != null) {
                chunk.put("source_url", e.sourceUrl());
            }
        }

        JsonNode reply = post("/internal/rag/answer", body);
        String answer = reply.path("answer").asText("");
        if (answer.isBlank()) {
            log.warn("AI runtime returned an empty answer");
            throw unavailable();
        }
        List<Source> sources = new ArrayList<>();
        for (JsonNode s : reply.path("sources")) {
            String title = s.path("source_title").asText("");
            if (!title.isBlank()) {
                sources.add(new Source(title, s.hasNonNull("source_url") ? s.get("source_url").asText() : null));
            }
        }
        return new GroundedAnswer(answer, reply.path("grounded").asBoolean(false), sources);
    }

    private JsonNode post(String path, JsonNode body) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(props.requestTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(BodyPublishers.ofByteArray(json.writeValueAsBytes(body)))
                    .build();
            HttpResponse<byte[]> response = http.send(request, BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                log.warn("AI runtime {} answered HTTP {}", path, response.statusCode());
                throw unavailable();
            }
            return json.readTree(response.body());
        } catch (IOException ex) {
            log.warn("AI runtime {} unreachable ({})", path, ex.getClass().getSimpleName());
            throw unavailable();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw unavailable();
        }
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                "The AI assistant is temporarily unavailable.");
    }
}
