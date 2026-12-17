package vn.edu.usth.hanoilens.modules.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code hanoilens.ai-runtime.*}: where the internal Python AI service listens and how the Q&A endpoint behaves.
 * The runtime is never reachable from the Android app, only from this backend.
 */
@ConfigurationProperties("hanoilens.ai-runtime")
public record AiRuntimeProperties(
        @DefaultValue("http://localhost:8000") String baseUrl,
        @DefaultValue("3") int connectTimeoutSeconds,
        @DefaultValue("30") int requestTimeoutSeconds,
        @DefaultValue("4") int topK,
        @DefaultValue("20") int maxQuestionsPerMinute) {
}
