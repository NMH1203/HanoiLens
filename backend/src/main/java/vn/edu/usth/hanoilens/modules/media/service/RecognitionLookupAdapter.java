package vn.edu.usth.hanoilens.modules.media.service;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.visit.RecognitionLookup;

@Service
/** Answers visit's {@link RecognitionLookup} from recognition_results (a media-owned table). */
class RecognitionLookupAdapter implements RecognitionLookup {

    /** recognition_results.result_status (V4) for a confident match; the API calls it RECOGNIZED. */
    private static final String CONFIDENT = "MATCHED";

    private final JdbcTemplate jdbc;

    RecognitionLookupAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<RecognitionRef> findRecognition(UUID recognitionId) {
        return jdbc.query("""
                SELECT r.id, r.user_id, r.landmark_id, r.result_status, p.visit_id
                  FROM recognition_results r
                  LEFT JOIN photos p ON p.id = r.photo_id
                 WHERE r.id = ?
                """, (rs, i) -> new RecognitionRef(rs.getObject("id", UUID.class),
                rs.getObject("user_id", UUID.class), rs.getObject("landmark_id", UUID.class),
                rs.getObject("visit_id", UUID.class), CONFIDENT.equals(rs.getString("result_status"))),
                recognitionId).stream().findFirst();
    }
}
