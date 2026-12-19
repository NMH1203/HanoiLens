package vn.edu.usth.hanoilens.modules.recap.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.usth.hanoilens.modules.visit.VisitEnded;

/**
 * Runs synchronously when a visit ends to insert the initial {@code PENDING} recap row inside an
 * isolated {@code PROPAGATION_REQUIRES_NEW} transaction.
 *
 * <p>Failure isolation guarantee (T39):
 * <ul>
 *   <li>On success, the {@code PENDING} recap row exists immediately before {@code POST /visits/{id}/end}
 *       returns {@code 202}.</li>
 *   <li>If inserting the {@code PENDING} recap throws an exception, only the inner recap transaction
 *       rolls back and the error is logged without rethrowing — so {@code visits.status = ENDED}
 *       still commits cleanly.</li>
 * </ul>
 */
@Component
public class RecapOnVisitEnded {

    private static final Logger log = LoggerFactory.getLogger(RecapOnVisitEnded.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate requiresNewTx;

    public RecapOnVisitEnded(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @EventListener
    public void on(VisitEnded event) {
        try {
            requiresNewTx.executeWithoutResult(status -> insertPendingRecap(event));
        } catch (RuntimeException ex) {
            log.error("Failed to create PENDING recap (isolated from visit end): recapId={} visitId={} exception={}",
                    event.recapId(), event.visitId(), ex.getClass().getSimpleName());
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
