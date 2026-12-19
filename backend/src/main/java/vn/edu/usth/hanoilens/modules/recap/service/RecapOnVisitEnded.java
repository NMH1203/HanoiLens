package vn.edu.usth.hanoilens.modules.recap.service;

import java.sql.Savepoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import vn.edu.usth.hanoilens.modules.visit.VisitEnded;

/**
 * Creates the initial recap in the visit transaction using a JDBC savepoint.
 *
 * <p>Failure isolation guarantee (T39):
 * <ul>
 *   <li>On success, the {@code PENDING} recap row exists immediately before {@code POST /visits/{id}/end}
 *       returns {@code 202}.</li>
 *   <li>If inserting the {@code PENDING} recap fails, the savepoint is rolled back and the visit
 *       can commit without a recap.</li>
 * </ul>
 */
@Component
public class RecapOnVisitEnded {

    private static final Logger log = LoggerFactory.getLogger(RecapOnVisitEnded.class);

    private final JdbcTemplate jdbc;

    public RecapOnVisitEnded(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @EventListener
    public void on(VisitEnded event) {
        Boolean created = jdbc.execute((ConnectionCallback<Boolean>) connection -> {
            Savepoint savepoint = connection.setSavepoint();
            try {
                insertPendingRecap(event);
            } catch (RuntimeException ex) {
                connection.rollback(savepoint);
                log.error("Failed to create PENDING recap: recapId={} visitId={} exception={}",
                        event.recapId(), event.visitId(), ex.getClass().getSimpleName());
                return false;
            } finally {
                connection.releaseSavepoint(savepoint);
            }
            return true;
        });
        if (Boolean.TRUE.equals(created)) {
            event.markRecapCreated();
        }
    }

    /** Public hook so integration tests can simulate a PENDING insert failure cleanly. */
    public void insertPendingRecap(VisitEnded event) {
        jdbc.update("""
                INSERT INTO recaps (id, user_id, visit_id, recap_type, status, created_at)
                VALUES (?, ?, ?, 'JOURNEY', 'PENDING', now())
                """, event.recapId(), event.userId(), event.visitId());
    }
}
