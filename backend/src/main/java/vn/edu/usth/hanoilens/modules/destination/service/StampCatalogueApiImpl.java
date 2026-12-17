package vn.edu.usth.hanoilens.modules.destination.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.StampCatalogueApi;
import vn.edu.usth.hanoilens.shared.Ids;

@Service
class StampCatalogueApiImpl implements StampCatalogueApi {

    private static final String SELECT = """
            SELECT s.id, s.destination_id, s.landmark_id, s.kind, s.title, s.icon_asset_url
              FROM stamps s
            """;

    private final JdbcTemplate jdbc;

    StampCatalogueApiImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public Optional<StampRef> heritageStamp(UUID destinationId) {
        // ON CONFLICT DO NOTHING: uq_stamps_heritage_destination makes a concurrent second insert a no-op.
        jdbc.update("""
                INSERT INTO stamps (id, destination_id, kind, title)
                SELECT ?, d.id, 'HERITAGE', left(d.name, 160)
                  FROM destinations d
                 WHERE d.id = ? AND d.status = 'PUBLISHED'
                ON CONFLICT DO NOTHING
                """, Ids.newId(), destinationId);
        return jdbc.query(SELECT + " WHERE s.destination_id = ? AND s.kind = 'HERITAGE' AND s.is_active",
                (rs, i) -> stamp(rs), destinationId).stream().findFirst();
    }

    @Override
    @Transactional
    public Optional<StampRef> landmarkStamp(UUID landmarkId) {
        jdbc.update("""
                INSERT INTO stamps (id, destination_id, kind, landmark_id, title)
                SELECT ?, l.destination_id, 'LANDMARK', l.id, left(l.name, 160)
                  FROM landmarks l
                  JOIN destinations d ON d.id = l.destination_id
                 WHERE l.id = ? AND d.status = 'PUBLISHED'
                ON CONFLICT DO NOTHING
                """, Ids.newId(), landmarkId);
        return jdbc.query(SELECT + " WHERE s.landmark_id = ? AND s.is_active",
                (rs, i) -> stamp(rs), landmarkId).stream().findFirst();
    }

    @Override
    @Transactional
    public List<DestinationStamps> catalogue() {
        jdbc.update("""
                INSERT INTO stamps (id, destination_id, kind, title)
                SELECT gen_random_uuid(), d.id, 'HERITAGE', left(d.name, 160)
                  FROM destinations d
                 WHERE d.status = 'PUBLISHED'
                   AND NOT EXISTS (SELECT 1 FROM stamps s WHERE s.destination_id = d.id AND s.kind = 'HERITAGE')
                ON CONFLICT DO NOTHING
                """);
        jdbc.update("""
                INSERT INTO stamps (id, destination_id, kind, landmark_id, title)
                SELECT gen_random_uuid(), l.destination_id, 'LANDMARK', l.id, left(l.name, 160)
                  FROM landmarks l
                  JOIN destinations d ON d.id = l.destination_id
                 WHERE d.status = 'PUBLISHED'
                   AND NOT EXISTS (SELECT 1 FROM stamps s WHERE s.landmark_id = l.id)
                ON CONFLICT DO NOTHING
                """);

        Map<UUID, String> names = new LinkedHashMap<>();
        Map<UUID, StampRef> heritage = new LinkedHashMap<>();
        Map<UUID, List<StampRef>> landmarks = new LinkedHashMap<>();
        jdbc.query("""
                SELECT d.name AS destination_name, s.id, s.destination_id, s.landmark_id, s.kind, s.title, s.icon_asset_url
                  FROM stamps s
                  JOIN destinations d ON d.id = s.destination_id
                 WHERE d.status = 'PUBLISHED' AND s.is_active
                 ORDER BY d.name, d.id, s.title, s.id
                """, rs -> {
            StampRef stamp = stamp(rs);
            names.putIfAbsent(stamp.destinationId(), rs.getString("destination_name"));
            if ("HERITAGE".equals(stamp.kind())) {
                heritage.put(stamp.destinationId(), stamp);
            } else {
                landmarks.computeIfAbsent(stamp.destinationId(), k -> new ArrayList<>()).add(stamp);
            }
        });

        List<DestinationStamps> result = new ArrayList<>();
        for (Map.Entry<UUID, String> destination : names.entrySet()) {
            StampRef heritageStamp = heritage.get(destination.getKey());
            if (heritageStamp != null) {                       // a destination without an active heritage stamp is skipped
                result.add(new DestinationStamps(destination.getKey(), destination.getValue(), heritageStamp,
                        landmarks.getOrDefault(destination.getKey(), List.of())));
            }
        }
        return result;
    }

    private static StampRef stamp(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new StampRef(rs.getObject("id", UUID.class), rs.getObject("destination_id", UUID.class),
                rs.getObject("landmark_id", UUID.class), rs.getString("kind"), rs.getString("title"),
                rs.getString("icon_asset_url"));
    }
}
