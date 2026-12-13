package vn.edu.usth.hanoilens.modules.destination.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Administrative writes of {@code destinations}. The JPA entity is a read model without setters, so writes are
 * plain SQL. Column names never come from the request: callers pass the fixed column names defined in
 * {@code DestinationAdminService}, and every value is bound as a parameter.
 */
@Repository
public class DestinationAdminRepository {

    /** The fields the publish rules look at, plus the current state of the row. */
    public record Row(UUID id, String status, String area, String summary, String historyText,
            String geofenceType) {
    }

    /**
     * Columns that need a cast on the bound value. JSON documents and GeoJSON are bound as text; the explicit
     * CAST(? AS text) keeps a NULL parameter from making the PostGIS function overload ambiguous.
     */
    private static final Map<String, String> PLACEHOLDERS = Map.of(
            "opening_hours", "CAST(? AS jsonb)",
            "visiting_windows", "CAST(? AS jsonb)",
            "boundary_geom", "ST_SetSRID(ST_GeomFromGeoJSON(CAST(? AS text)), 4326)");

    private final JdbcTemplate jdbc;

    DestinationAdminRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Row lock: two administrators cannot edit or publish the same destination at once. */
    public Optional<Row> lock(UUID id) {
        return jdbc.query("""
                SELECT id, status, area, summary, history_text, geofence_type
                  FROM destinations
                 WHERE id = ?
                   FOR UPDATE
                """, (rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getString("status"),
                rs.getString("area"), rs.getString("summary"), rs.getString("history_text"),
                rs.getString("geofence_type")), id)
                .stream().findFirst();
    }

    /**
     * Inserts a DRAFT row. {@code columns} maps column name to value and must contain every NOT NULL column
     * without a default (slug, name, district, geofence_type and the CIRCLE centre/radius).
     *
     * @throws org.springframework.dao.DuplicateKeyException if the slug is already taken
     */
    public void insertDraft(UUID id, Map<String, Object> columns) {
        List<String> names = new ArrayList<>(columns.keySet());
        List<Object> args = new ArrayList<>();
        args.add(id);
        names.forEach(n -> args.add(columns.get(n)));
        String placeholders = String.join(", ", names.stream().map(DestinationAdminRepository::placeholder).toList());
        jdbc.update("INSERT INTO destinations (id, status, " + String.join(", ", names) + ") VALUES (?, 'DRAFT', "
                + placeholders + ")", args.toArray());
    }

    /**
     * Applies only the given columns and bumps {@code updated_at}.
     *
     * @throws org.springframework.dao.DuplicateKeyException if a changed slug is already taken
     */
    public void update(UUID id, Map<String, Object> columns) {
        List<String> assignments = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        columns.forEach((name, value) -> {
            assignments.add(name + " = " + placeholder(name));
            args.add(value);
        });
        assignments.add("updated_at = now()");
        args.add(id);
        jdbc.update("UPDATE destinations SET " + String.join(", ", assignments) + " WHERE id = ?", args.toArray());
    }

    public void publish(UUID id) {
        jdbc.update("UPDATE destinations SET status = 'PUBLISHED', updated_at = now() WHERE id = ?", id);
    }

    public void unpublish(UUID id) {
        jdbc.update("UPDATE destinations SET status = 'DRAFT', updated_at = now() WHERE id = ?", id);
    }

    /**
     * True when PostGIS can parse the GeoJSON and it is a valid, non-empty POLYGON or MULTIPOLYGON: the same rule
     * as the database check {@code ck_destinations_boundary_geom}, applied first so a bad shape is a 422 and not
     * a generic constraint error. Call it last: a parse failure aborts the current transaction.
     */
    public boolean isValidBoundary(String geoJson) {
        try {
            Boolean ok = jdbc.queryForObject("""
                    SELECT GeometryType(g) IN ('POLYGON', 'MULTIPOLYGON') AND ST_IsValid(g) AND NOT ST_IsEmpty(g)
                      FROM (SELECT ST_SetSRID(ST_GeomFromGeoJSON(CAST(? AS text)), 4326) AS g) t
                    """, Boolean.class, geoJson);
            return Boolean.TRUE.equals(ok);
        } catch (org.springframework.dao.DataAccessException ex) {
            return false;
        }
    }

    private static String placeholder(String column) {
        return PLACEHOLDERS.getOrDefault(column, "?");
    }
}
