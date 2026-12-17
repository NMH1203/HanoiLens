package vn.edu.usth.hanoilens.shared;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

/**
 * Dedicated sliding-window limiter for {@code AI_INFERENCE} endpoints ({@code POST /v1/ai/*}, T36).
 */
@Component
public class AiRateLimiter {

    public static final String HEADER_LIMIT = "RateLimit-Limit";
    public static final String HEADER_REMAINING = "RateLimit-Remaining";
    public static final String HEADER_RESET = "RateLimit-Reset";

    public record Quota(boolean allowed, int limit, int remaining, long resetSeconds) {

        public HttpHeaders toHeaders() {
            HttpHeaders headers = new HttpHeaders();
            headers.set(HEADER_LIMIT, String.valueOf(limit));
            headers.set(HEADER_REMAINING, String.valueOf(remaining));
            headers.set(HEADER_RESET, String.valueOf(resetSeconds));
            return headers;
        }
    }

    public static class ExceededException extends RuntimeException {
        private final Quota quota;

        public ExceededException(Quota quota) {
            super("AI rate limit exceeded. Please wait before sending another request.");
            this.quota = quota;
        }

        public Quota quota() {
            return quota;
        }
    }

    private final AiProperties props;
    private final Clock clock;
    private final ConcurrentHashMap<UUID, Deque<Instant>> windows = new ConcurrentHashMap<>();

    @Autowired
    public AiRateLimiter(AiProperties props) {
        this(props, Clock.systemUTC());
    }

    public AiRateLimiter(AiProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
    }

    public Quota checkOrThrow(UUID userId) {
        int limit = props.rateLimitMax();
        Duration window = props.rateLimitWindow();
        Instant now = clock.instant();
        Instant cutoff = now.minus(window);

        Deque<Instant> timestamps = windows.computeIfAbsent(userId, k -> new ArrayDeque<>());
        Quota quota;
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && !timestamps.peekFirst().isAfter(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= limit) {
                Instant oldest = timestamps.peekFirst();
                long reset = oldest == null
                        ? Math.max(1L, window.toSeconds())
                        : Math.max(1L, Duration.between(now, oldest.plus(window)).toSeconds() + 1L);
                quota = new Quota(false, limit, 0, reset);
            } else {
                timestamps.addLast(now);
                int remaining = Math.max(0, limit - timestamps.size());
                Instant oldest = timestamps.peekFirst();
                long reset = oldest == null
                        ? Math.max(1L, window.toSeconds())
                        : Math.max(1L, Duration.between(now, oldest.plus(window)).toSeconds());
                quota = new Quota(true, limit, remaining, reset);
            }
        }

        if (windows.size() > 20_000) {
            windows.entrySet().removeIf(e -> {
                synchronized (e.getValue()) {
                    return e.getValue().isEmpty() || !e.getValue().peekLast().isAfter(cutoff);
                }
            });
        }

        if (!quota.allowed()) {
            throw new ExceededException(quota);
        }
        return quota;
    }
}
