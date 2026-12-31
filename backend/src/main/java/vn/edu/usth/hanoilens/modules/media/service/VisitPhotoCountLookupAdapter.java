package vn.edu.usth.hanoilens.modules.media.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.visit.VisitPhotoCountLookup;

@Service
/** Answers visit's {@link VisitPhotoCountLookup} from media-owned {@code photos}. */
class VisitPhotoCountLookupAdapter implements VisitPhotoCountLookup {

    private final JdbcTemplate jdbc;

    VisitPhotoCountLookupAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Integer> countReadyPhotosByVisitIds(Collection<UUID> visitIds) {
        Map<UUID, Integer> counts = new HashMap<>();
        if (visitIds == null || visitIds.isEmpty()) {
            return counts;
        }
        String placeholders = visitIds.stream().map(id -> "?").collect(Collectors.joining(","));
        jdbc.query("SELECT visit_id, count(*) AS n FROM photos "
                        + "WHERE visit_id IN (" + placeholders + ") "
                        + "AND processing_status = 'READY' "
                        + "GROUP BY visit_id",
                rs -> {
                    counts.put(rs.getObject("visit_id", UUID.class), rs.getInt("n"));
                },
                visitIds.toArray());
        return counts;
    }
}
