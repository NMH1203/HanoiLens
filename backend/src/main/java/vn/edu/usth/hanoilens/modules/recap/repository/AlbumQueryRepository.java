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
import vn.edu.usth.hanoilens.modules.recap.entity.Album;
import vn.edu.usth.hanoilens.shared.Cursors.Keyset;

/**
 * Dynamic keyset-paginated listing of a user's {@code JOURNEY} albums ordered by
 * {@code createdAt DESC, id DESC}, backed by {@code idx_albums_user_created_at} (Task T49).
 */
@Repository
public class AlbumQueryRepository {

    public record Filter(String status, Keyset after) {
    }

    private final EntityManager em;

    public AlbumQueryRepository(EntityManager em) {
        this.em = em;
    }

    public List<Album> findForUser(UUID userId, Filter filter, int limit) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Album> query = cb.createQuery(Album.class);
        Root<Album> root = query.from(Album.class);

        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(root.get("userId"), userId));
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
