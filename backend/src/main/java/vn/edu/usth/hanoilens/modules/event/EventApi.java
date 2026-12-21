package vn.edu.usth.hanoilens.modules.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Published application-service interface of the event module for cross-module consumers such as
 * {@code recap} (Spring Modulith boundary, ARCHITECTURE.md §11.3).
 */
public interface EventApi {

    record ActiveEventRef(UUID id, String title, Instant startsAt, Instant endsAt) {
    }

    /**
     * Returns {@code APPROVED} cultural events linked to {@code destinationId} that overlap
     * {@code [windowStart, windowEnd]}, ordered by {@code startsAt ASC, id ASC}.
     */
    List<ActiveEventRef> findApprovedEventsDuring(
            UUID destinationId, Instant windowStart, Instant windowEnd, int limit);
}
