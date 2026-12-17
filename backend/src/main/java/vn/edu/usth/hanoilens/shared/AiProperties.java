package vn.edu.usth.hanoilens.shared;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for the internal FastAPI AI runtime and AI_INFERENCE rate limits (T36).
 */
@ConfigurationProperties(prefix = "hanoilens.ai")
public record AiProperties(
        String baseUrl,
        Duration connectTimeout,
        Duration readTimeout,
        Double visionConfidenceThreshold,
        Integer ragTopK,
        Integer rateLimitMax,
        Duration rateLimitWindow,
        Integer retryAfterSeconds) {

    public AiProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = "http://localhost:8001";
        } else if (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()) {
            connectTimeout = Duration.ofSeconds(5);
        }
        if (readTimeout == null || readTimeout.isZero() || readTimeout.isNegative()) {
            readTimeout = Duration.ofSeconds(20);
        }
        if (visionConfidenceThreshold == null || visionConfidenceThreshold <= 0.0 || visionConfidenceThreshold > 1.0) {
            visionConfidenceThreshold = 0.75;
        }
        if (ragTopK == null || ragTopK < 1) {
            ragTopK = 4;
        }
        if (rateLimitMax == null || rateLimitMax < 1) {
            rateLimitMax = 30;
        }
        if (rateLimitWindow == null || rateLimitWindow.isZero() || rateLimitWindow.isNegative()) {
            rateLimitWindow = Duration.ofMinutes(1);
        }
        if (retryAfterSeconds == null || retryAfterSeconds < 1) {
            retryAfterSeconds = 15;
        }
    }

    public static AiProperties defaults() {
        return new AiProperties(null, null, null, null, null, null, null, null);
    }
}
