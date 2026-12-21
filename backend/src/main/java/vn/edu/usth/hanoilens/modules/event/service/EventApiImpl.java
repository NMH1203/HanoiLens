package vn.edu.usth.hanoilens.modules.event.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.event.EventApi;
import vn.edu.usth.hanoilens.modules.event.entity.CulturalEvent;
import vn.edu.usth.hanoilens.modules.event.repository.CulturalEventQueryRepository;

@Service
@Transactional(readOnly = true)
class EventApiImpl implements EventApi {

    private final CulturalEventQueryRepository events;

    EventApiImpl(CulturalEventQueryRepository events) {
        this.events = events;
    }

    @Override
    public List<ActiveEventRef> findApprovedEventsDuring(
            UUID destinationId, Instant windowStart, Instant windowEnd, int limit) {
        if (destinationId == null || windowStart == null || windowEnd == null || limit <= 0) {
            return List.of();
        }
        Instant from = windowEnd.isBefore(windowStart) ? windowEnd : windowStart;
        Instant to = windowEnd.isBefore(windowStart) ? windowStart : windowEnd;
        List<CulturalEvent> rows = events.findApproved(
                new CulturalEventQueryRepository.Filter(from, to, null, List.of(destinationId), null, null),
                to,
                limit);
        List<CulturalEvent> capped = rows.size() > limit ? rows.subList(0, limit) : rows;
        return capped.stream()
                .map(e -> new ActiveEventRef(e.getId(), e.getTitle(), e.getStartsAt(), e.getEndsAt()))
                .toList();
    }
}
