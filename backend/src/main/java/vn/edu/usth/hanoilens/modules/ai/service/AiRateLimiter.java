package vn.edu.usth.hanoilens.modules.ai.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.edu.usth.hanoilens.modules.ai.config.AiRuntimeProperties;
import vn.edu.usth.hanoilens.shared.ApiException;

/**
 * Per-user sliding window for the AI_INFERENCE rate-limit group (every answer costs embedding + generation).
 * In-memory, so it is per instance; replace with a shared store before running several replicas.
 */
@Component
class AiRateLimiter {

    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final int maxPerWindow;
    private final ConcurrentHashMap<UUID, Deque<Instant>> calls = new ConcurrentHashMap<>();

    AiRateLimiter(AiRuntimeProperties props) {
        this.maxPerWindow = props.maxQuestionsPerMinute();
    }

    void check(UUID userId) {
        Instant now = Instant.now();
        Deque<Instant> window = calls.computeIfAbsent(userId, k -> new ArrayDeque<>());
        boolean exceeded;
        synchronized (window) {
            while (!window.isEmpty() && window.peekFirst().isBefore(now.minus(WINDOW))) {
                window.pollFirst();
            }
            exceeded = window.size() >= maxPerWindow;
            if (!exceeded) {
                window.addLast(now);
            }
        }
        if (calls.size() > 50_000) {
            calls.entrySet().removeIf(e -> {
                synchronized (e.getValue()) {
                    return e.getValue().isEmpty() || e.getValue().peekLast().isBefore(now.minus(WINDOW));
                }
            });
        }
        if (exceeded) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many questions. Try again in a moment.");
        }
    }
}
