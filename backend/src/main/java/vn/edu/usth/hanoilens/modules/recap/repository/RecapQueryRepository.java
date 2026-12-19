package vn.edu.usth.hanoilens.modules.recap.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import vn.edu.usth.hanoilens.modules.recap.entity.Recap;
import vn.edu.usth.hanoilens.shared.Cursors.Keyset;

/**
 * Dynamic keyset-paginated listing of a user's recaps ordered by {@code createdAt DESC, id DESC}.
 */
@Repository
public class RecapQueryRepository {

    public record Filter(String dbRecapType, String status, Keyset after) {
    }

    private final EntityManager em;

    public RecapQueryRepository(EntityManager em) {
        this.em = em;
    }

    public List<Recap> findForUser(UUID userId, Filter filter, int limit) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Recap> query = cb.createQuery(Recap.class);
        Root<Recap> root = query.from(Recap.class);

        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(root.get("userId"), userId));
        if (filter.dbRecapType() != null) {
            predicates.add(cb.equal(root.get("recapType"), filter.dbRecapType()));
        }
        if (filter.status() != null) {
            predicates.add(cb.equal(root.get("status"), filter.status()));
        }
        if (filter.after() != null) {
            Predicate olderCreated = cb.lessThan(root.get("createdAt"), filter.after().at());
            Predicate sameCreatedSmallerId = cb.and(
                    cb.equal(root.get("createdAt"), filter.after().at()),
                    cb.lessThan(root.get("id"), filter.after().id()));
            predicates.add(cb.or(olderCreated, sameCreatedSmallerId));
        }

        query.where(predicates.toArray(Predicate[]::new))
                .orderBy(cb.desc(root.get("createdAt")), cb.desc(root.get("id")));
        return em.createQuery(query)
                .setMaxResults(limit + 1)
                .getResultList();
    }
}
