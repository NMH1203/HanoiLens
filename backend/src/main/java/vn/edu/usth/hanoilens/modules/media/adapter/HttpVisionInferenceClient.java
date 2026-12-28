package vn.edu.usth.hanoilens.modules.media.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import vn.edu.usth.hanoilens.shared.AiGatewayException;
import vn.edu.usth.hanoilens.shared.AiProperties;

/**
 * HTTP adapter calling {@code POST /internal/vision/classify} on the FastAPI AI runtime.
 */
@Component
public class HttpVisionInferenceClient implements VisionInferenceClient {

    private final AiProperties props;
    private final ObjectMapper mapper;
    private final HttpClient httpClient;

    @Autowired
    public HttpVisionInferenceClient(AiProperties props, ObjectMapper mapper) {
        this(props, mapper, HttpClient.newBuilder()
                .connectTimeout(props.connectTimeout())
                .build());
    }

    public HttpVisionInferenceClient(AiProperties props, ObjectMapper mapper, HttpClient httpClient) {
        this.props = props;
        this.mapper = mapper;
        this.httpClient = httpClient;
    }

    @Override
    public VisionPrediction classify(VisionClassifyCommand command) {
        try {
            // Strictly allowlisted fields: no coordinates, no user identifiers, no raw device metadata.
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("image_base64", Base64.getEncoder().encodeToString(command.sanitizedImageBytes()));
            payload.put("content_type", command.contentType());
            if (command.destinationId() != null) {
                payload.put("destination_id", command.destinationId().toString());
            }

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(props.baseUrl() + "/internal/vision/classify"))
                    .timeout(props.readTimeout())
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new AiGatewayException("Vision runtime returned non-success status.", props.retryAfterSeconds());
            }

            JsonNode root = mapper.readTree(response.body());
            if (root == null || !root.isObject() || !root.hasNonNull("confidence")) {
                throw new AiGatewayException("Vision runtime returned malformed payload.", props.retryAfterSeconds());
            }

            double confidence = root.get("confidence").asDouble(Double.NaN);
            if (!Double.isFinite(confidence) || confidence < 0.0 || confidence > 1.0) {
                throw new AiGatewayException("Vision runtime returned out-of-range confidence.", props.retryAfterSeconds());
            }

            String landmarkId = readOptionalText(root, "landmark_id");
            if (landmarkId == null) {
                landmarkId = readOptionalText(root, "landmarkId");
            }
            return new VisionPrediction(landmarkId, confidence);
        } catch (AiGatewayException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AiGatewayException("Vision inference interrupted.", props.retryAfterSeconds(), ex);
        } catch (IOException | RuntimeException ex) {
            throw new AiGatewayException("Vision inference unavailable.", props.retryAfterSeconds(), ex);
        }
    }

    private static String readOptionalText(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        String val = child.asText("").trim();
        return val.isEmpty() ? null : val;
    }
}
