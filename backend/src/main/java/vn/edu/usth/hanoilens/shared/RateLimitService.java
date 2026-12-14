package vn.edu.usth.hanoilens.shared;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * In-memory sliding-window rate limiter producing standard {@code RateLimit-*} metadata ({@code docs/API.md} §14).
 */
@Service
public class RateLimitService {

    private static final int MAX_TRACKED_BUCKETS = 50_000;

    public record Decision(boolean allowed, int limit, int remaining, long resetSeconds) {
    }

    private final RateLimitProperties props;
    private final Clock clock;
    private final ConcurrentHashMap<String, Deque<Instant>> buckets = new ConcurrentHashMap<>();

    @Autowired
    public RateLimitService(RateLimitProperties props) {
        this(props, Clock.systemUTC());
    }

    public RateLimitService(RateLimitProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
    }

    public boolean isEnabled() {
        return Boolean.TRUE.equals(props.enabled());
    }

    public Decision tryAcquire(RateLimitGroup group, String subjectKey) {
        int limit = props.limitFor(group);
        Duration windowDuration = props.window();
        if (!isEnabled()) {
            return new Decision(true, limit, limit, Math.max(1L, windowDuration.toSeconds()));
        }

        Instant now = clock.instant();
        Instant cutoff = now.minus(windowDuration);
        String bucketKey = group.name() + ":" + (subjectKey == null || subjectKey.isBlank() ? "anon" : subjectKey);
        Deque<Instant> timestamps = buckets.computeIfAbsent(bucketKey, k -> new ArrayDeque<>());

        boolean allowed;
        int remaining;
        long resetSeconds;

        synchronized (timestamps) {
            while (!timestamps.isEmpty() && !timestamps.peekFirst().isAfter(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= limit) {
                allowed = false;
                remaining = 0;
                Instant oldest = timestamps.peekFirst();
                resetSeconds = oldest == null
                        ? Math.max(1L, windowDuration.toSeconds())
                        : Math.max(1L, Duration.between(now, oldest.plus(windowDuration)).toSeconds() + 1L);
            } else {
                timestamps.addLast(now);
                allowed = true;
                remaining = Math.max(0, limit - timestamps.size());
                Instant oldest = timestamps.peekFirst();
                resetSeconds = oldest == null
                        ? Math.max(1L, windowDuration.toSeconds())
                        : Math.max(1L, Duration.between(now, oldest.plus(windowDuration)).toSeconds());
            }
        }

        if (buckets.size() > MAX_TRACKED_BUCKETS) {
            evictExpired(cutoff);
        }
        return new Decision(allowed, limit, remaining, resetSeconds);
    }

    private void evictExpired(Instant cutoff) {
        buckets.entrySet().removeIf(entry -> {
            Deque<Instant> q = entry.getValue();
            synchronized (q) {
                return q.isEmpty() || !q.peekLast().isAfter(cutoff);
            }
        });
    }
}
