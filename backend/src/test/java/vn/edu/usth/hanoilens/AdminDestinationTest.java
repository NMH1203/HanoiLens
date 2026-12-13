package vn.edu.usth.hanoilens;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;

/**
 * Destination administration: ADMIN only (a USER gets 403), every change is audited, and a destination is
 * visible on the public API only once it is PUBLISHED.
 */
class AdminDestinationTest extends EventAdminTestBase {

    private static final ResultMatcher MATCHES_SPEC =
            openApi().isValid(Path.of("openapi.yaml").toAbsolutePath().toUri().toString());

    // A spot no seed or other test uses, so "nearby" assertions are about this destination alone.
    private static final double LAT = 21.2123;
    private static final double LNG = 105.9123;

    private static String slug() {
        return "adm-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private static String createBody(String slug, String name) {
        return """
                {"slug":"%s","name":"%s","area":"CENTRAL","district":"Hoàn Kiếm","summary":"Tóm tắt ngắn",
                 "geofence":{"type":"CIRCLE","center":{"latitude":%s,"longitude":%s},"radiusMeters":120}}
                """.formatted(slug, name, LAT, LNG);
    }

    private ResultActions send(String token, String method, String path, String body) throws Exception {
        var builder = switch (method) {
            case "PATCH" -> patch(path);
            case "GET" -> get(path);
            default -> post(path);
        };
        builder.with(freshClient());
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return mvc.perform(body == null ? builder : builder.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Creates a draft through the API and returns its id. */
    private UUID createDraft(String admin, String name) throws Exception {
        String response = send(admin, "POST", "/v1/admin/destinations", createBody(slug(), name))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(response).at("/data/id").asText());
    }

    private String statusOf(UUID id) {
        return jdbc.queryForObject("SELECT status FROM destinations WHERE id = ?", String.class, id);
    }

    private int auditRows(UUID targetId, String action) {
        return jdbc.queryForObject("SELECT count(*) FROM admin_audit_logs WHERE target_id = ? AND action = ?",
                Integer.class, targetId, action);
    }

    private int destinationCount() {
        return jdbc.queryForObject("SELECT count(*) FROM destinations", Integer.class);
    }

    private int auditCount() {
        return jdbc.queryForObject("SELECT count(*) FROM admin_audit_logs", Integer.class);
    }

    private List<String> publicIds(String path) throws Exception {
        String body = send(null, "GET", path, null).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        return json.readTree(body).at("/data").findValuesAsText("id");
    }

    // ---- 1. USER gets 403 ---------------------------------------------------------------------------

    @Test
    void aUserIsForbiddenAndNothingChanges() throws Exception {
        String admin = adminToken();
        String user = userToken();
        UUID draft = createDraft(admin, "Cho USER thử");
        int destinations = destinationCount();
        int audits = auditCount();

        send(user, "POST", "/v1/admin/destinations", createBody(slug(), "USER tạo"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        send(user, "PATCH", "/v1/admin/destinations/" + draft, "{\"name\":\"USER sửa\"}")
                .andExpect(status().isForbidden());
        send(user, "POST", "/v1/admin/destinations/" + draft + "/publish", null).andExpect(status().isForbidden());

        assertThat(statusOf(draft)).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT name FROM destinations WHERE id = ?", String.class, draft))
                .isEqualTo("Cho USER thử");
        assertThat(destinationCount()).isEqualTo(destinations);
        assertThat(auditCount()).isEqualTo(audits);            // a refused call is not an admin action
    }

    @Test
    void anAnonymousCallerIsUnauthorised() throws Exception {
        send(null, "POST", "/v1/admin/destinations", createBody(slug(), "Ẩn danh")).andExpect(status().isUnauthorized());
        send(null, "PATCH", "/v1/admin/destinations/" + UUID.randomUUID(), "{\"name\":\"x\"}")
                .andExpect(status().isUnauthorized());
        send(null, "POST", "/v1/admin/destinations/" + UUID.randomUUID() + "/publish", null)
                .andExpect(status().isUnauthorized());
    }

    // ---- 2. every change is audited -----------------------------------------------------------------

    @Test
    void createUpdateAndPublishEachWriteOneAuditRecord() throws Exception {
        String admin = adminToken();
        UUID adminId = userIdOf(admin);
        String slug = slug();

        String created = send(admin, "POST", "/v1/admin/destinations", createBody(slug, "Điểm đến kiểm toán"))
                .andExpect(status().isCreated()).andExpect(MATCHES_SPEC)
                .andExpect(jsonPath("$.data.slug").value(slug))
                .andExpect(jsonPath("$.data.area").value("CENTRAL"))
                .andExpect(jsonPath("$.data.geofence.type").value("CIRCLE"))
                .andExpect(jsonPath("$.data.geofence.radiusMeters").value(120))
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(json.readTree(created).at("/data/id").asText());

        assertThat(statusOf(id)).isEqualTo("DRAFT");
        assertThat(auditRows(id, "DESTINATION_CREATE")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT admin_user_id FROM admin_audit_logs WHERE target_id = ?",
                UUID.class, id)).isEqualTo(adminId);

        send(admin, "PATCH", "/v1/admin/destinations/" + id, """
                {"name":"Tên đã sửa","description":"Lịch sử chi tiết","bestTime":"MORNING","estimatedMinutes":45,
                 "isFeatured":true,"geofence":{"type":"CIRCLE","center":{"latitude":%s,"longitude":%s},
                 "radiusMeters":200}}""".formatted(LAT, LNG))
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC)
                .andExpect(jsonPath("$.data.name").value("Tên đã sửa"))
                .andExpect(jsonPath("$.data.description").value("Lịch sử chi tiết"))
                .andExpect(jsonPath("$.data.bestTime").value("MORNING"))
                .andExpect(jsonPath("$.data.estimatedMinutes").value(45))
                .andExpect(jsonPath("$.data.geofence.radiusMeters").value(200));
        assertThat(auditRows(id, "DESTINATION_UPDATE")).isEqualTo(1);

        send(admin, "POST", "/v1/admin/destinations/" + id + "/publish", null)
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");
        assertThat(auditRows(id, "DESTINATION_PUBLISH")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_audit_logs WHERE target_id = ?",
                Integer.class, id)).isEqualTo(3);
    }

    @Test
    void theAuditDetailsNameTheChangedFieldsButNotTheirValues() throws Exception {
        String admin = adminToken();
        UUID id = createDraft(admin, "Giá trị bí mật ABC");
        send(admin, "PATCH", "/v1/admin/destinations/" + id,
                "{\"summary\":\"Nội dung tóm tắt riêng XYZ\",\"isFeatured\":true}").andExpect(status().isOk());

        String details = jdbc.queryForObject(
                "SELECT details::text FROM admin_audit_logs WHERE target_id = ? AND action = 'DESTINATION_UPDATE'",
                String.class, id);
        assertThat(details).contains("summary").contains("isFeatured")
                .doesNotContain("XYZ").doesNotContain("latitude");
    }

    @Test
    void rejectedActionsLeaveNoChangeAndNoAuditRecord() throws Exception {
        String admin = adminToken();
        UUID id = createDraft(admin, "Bị từ chối");
        int audits = auditCount();

        // incomplete: no description yet
        send(admin, "POST", "/v1/admin/destinations/" + id + "/publish", null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("DESTINATION_INCOMPLETE"))
                .andExpect(jsonPath("$.error.details[0].field").value("description"));
        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"status\":\"PUBLISHED\"}")
                .andExpect(status().isUnprocessableEntity());
        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"area\":\"MARS\"}")
                .andExpect(status().isUnprocessableEntity());
        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{}").andExpect(status().isUnprocessableEntity());
        send(admin, "PATCH", "/v1/admin/destinations/" + UUID.randomUUID(), "{\"name\":\"x\"}")
                .andExpect(status().isNotFound());
        send(admin, "POST", "/v1/admin/destinations/not-a-uuid/publish", null).andExpect(status().isNotFound());

        assertThat(statusOf(id)).isEqualTo("DRAFT");
        assertThat(auditCount()).isEqualTo(audits);
    }

    // ---- 3. only PUBLISHED destinations are public --------------------------------------------------

    @Test
    void aDraftIsInvisibleOnEveryPublicEndpointUntilItIsPublished() throws Exception {
        String admin = adminToken();
        String name = "Bản nháp " + UUID.randomUUID();
        UUID id = createDraft(admin, name);
        UUID landmark = UUID.randomUUID();
        jdbc.update("INSERT INTO landmarks (id, destination_id, name, is_checkpoint) VALUES (?, ?, 'Điểm nhỏ', false)",
                landmark, id);
        String nearby = "/v1/destinations/nearby?latitude=" + LAT + "&longitude=" + LNG + "&radiusMeters=100&limit=50";
        String listing = "/v1/destinations?limit=50&sort=NEWEST&search=" + name;

        // DRAFT: hidden everywhere, even though the row exists and the geofence matches the query point.
        send(null, "GET", "/v1/destinations/" + id, null).andExpect(status().isNotFound());
        send(null, "GET", "/v1/destinations/" + id + "/landmarks", null).andExpect(status().isNotFound());
        send(null, "GET", "/v1/landmarks/" + landmark, null).andExpect(status().isNotFound());
        assertThat(publicIds(listing)).doesNotContain(id.toString());
        assertThat(publicIds(nearby)).doesNotContain(id.toString());
        send(userToken(), "POST", "/v1/destinations/" + id + "/arrival-checks", """
                {"position":{"latitude":%s,"longitude":%s},"accuracyMeters":10,"observedAt":"%s"}"""
                .formatted(LAT, LNG, java.time.Instant.now())).andExpect(status().isNotFound());

        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"description\":\"Đã đủ nội dung\"}")
                .andExpect(status().isOk());
        send(null, "GET", "/v1/destinations/" + id, null).andExpect(status().isNotFound());   // still a draft
        send(admin, "POST", "/v1/admin/destinations/" + id + "/publish", null).andExpect(status().isOk());

        // PUBLISHED: now visible.
        send(null, "GET", "/v1/destinations/" + id, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value(name));
        send(null, "GET", "/v1/destinations/" + id + "/landmarks", null).andExpect(status().isOk());
        send(null, "GET", "/v1/landmarks/" + landmark, null).andExpect(status().isOk());
        assertThat(publicIds(listing)).contains(id.toString());
        assertThat(publicIds(nearby)).contains(id.toString());
    }

    @Test
    void aPublishedDestinationMustStayCompleteAndCanBeEdited() throws Exception {
        String admin = adminToken();
        UUID id = createDraft(admin, "Đã công bố");
        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"description\":\"Nội dung\"}").andExpect(status().isOk());
        send(admin, "POST", "/v1/admin/destinations/" + id + "/publish", null).andExpect(status().isOk());

        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"name\":\"Tên mới sau công bố\"}")
                .andExpect(status().isOk());
        send(null, "GET", "/v1/destinations/" + id, null).andExpect(jsonPath("$.data.name").value("Tên mới sau công bố"));

        int audits = auditCount();
        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"description\":null}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("DESTINATION_INCOMPLETE"));
        assertThat(jdbc.queryForObject("SELECT history_text FROM destinations WHERE id = ?", String.class, id))
                .isEqualTo("Nội dung");
        assertThat(auditCount()).isEqualTo(audits);

        send(admin, "POST", "/v1/admin/destinations/" + id + "/publish", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("INVALID_DESTINATION_STATE"));
        assertThat(auditRows(id, "DESTINATION_PUBLISH")).isEqualTo(1);
    }

    // ---- validation ---------------------------------------------------------------------------------

    @Test
    void createValidatesTheBody() throws Exception {
        String admin = adminToken();
        String ok = createBody(slug(), "Hợp lệ");

        send(admin, "POST", "/v1/admin/destinations", "{}").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.length()").value(6));      // all required fields reported
        send(admin, "POST", "/v1/admin/destinations", ok.replace("CENTRAL", "NOWHERE"))
                .andExpect(status().isUnprocessableEntity());
        send(admin, "POST", "/v1/admin/destinations", createBody("Bad Slug!", "x"))
                .andExpect(status().isUnprocessableEntity());
        send(admin, "POST", "/v1/admin/destinations", ok.replace("\"radiusMeters\":120", "\"radiusMeters\":0"))
                .andExpect(status().isUnprocessableEntity());
        send(admin, "POST", "/v1/admin/destinations", ok.replace("\"radiusMeters\":120", "\"radiusMeters\":999999"))
                .andExpect(status().isUnprocessableEntity());
        send(admin, "POST", "/v1/admin/destinations", ok.replace(String.valueOf(LAT), "91"))
                .andExpect(status().isUnprocessableEntity());
        send(admin, "POST", "/v1/admin/destinations", ok.replace("CIRCLE", "POLYGON"))
                .andExpect(status().isUnprocessableEntity());
        send(admin, "POST", "/v1/admin/destinations", ok.replace("\"summary\"", "\"status\":\"PUBLISHED\",\"summary\""))
                .andExpect(status().isUnprocessableEntity());              // status is not client-writable
        send(admin, "POST", "/v1/admin/destinations", "[]").andExpect(status().isUnprocessableEntity());
    }

    @Test
    void aSlugCanOnlyBeUsedOnce() throws Exception {
        String admin = adminToken();
        String slug = slug();
        send(admin, "POST", "/v1/admin/destinations", createBody(slug, "Một")).andExpect(status().isCreated());
        int audits = auditCount();

        send(admin, "POST", "/v1/admin/destinations", createBody(slug, "Hai")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SLUG_TAKEN"));
        UUID other = createDraft(admin, "Khác");
        send(admin, "PATCH", "/v1/admin/destinations/" + other, "{\"slug\":\"" + slug + "\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("SLUG_TAKEN"));
        assertThat(auditCount()).isEqualTo(audits + 1);                        // only the successful createDraft
    }

    // ---- unpublish ----------------------------------------------------------------------------------

    @Test
    void unpublishHidesTheDestinationAgainAndIsAudited() throws Exception {
        String admin = adminToken();
        UUID id = createDraft(admin, "Gỡ công bố");
        send(admin, "POST", "/v1/admin/destinations/" + id + "/unpublish", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("INVALID_DESTINATION_STATE"));   // a draft has nothing to undo
        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"description\":\"Nội dung\"}").andExpect(status().isOk());
        send(admin, "POST", "/v1/admin/destinations/" + id + "/publish", null).andExpect(status().isOk());
        send(null, "GET", "/v1/destinations/" + id, null).andExpect(status().isOk());

        send(admin, "POST", "/v1/admin/destinations/" + id + "/unpublish", null)
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC);
        assertThat(statusOf(id)).isEqualTo("DRAFT");
        assertThat(auditRows(id, "DESTINATION_UNPUBLISH")).isEqualTo(1);
        send(null, "GET", "/v1/destinations/" + id, null).andExpect(status().isNotFound());

        send(admin, "POST", "/v1/admin/destinations/" + id + "/publish", null).andExpect(status().isOk());   // restorable
        send(null, "GET", "/v1/destinations/" + id, null).andExpect(status().isOk());
        send(userToken(), "POST", "/v1/admin/destinations/" + id + "/unpublish", null).andExpect(status().isForbidden());
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");
    }

    // ---- opening hours / visiting windows -----------------------------------------------------------

    @Test
    void openingHoursAndVisitingWindowsAreStoredAndCanBeCleared() throws Exception {
        String admin = adminToken();
        UUID id = createDraft(admin, "Giờ mở cửa");

        send(admin, "PATCH", "/v1/admin/destinations/" + id, """
                {"openingHours":{"mon":"08:00-17:00","sun":"closed"},"visitingWindows":{"bestMonths":[10,11]}}""")
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC)
                .andExpect(jsonPath("$.data.openingHours.mon").value("08:00-17:00"))
                .andExpect(jsonPath("$.data.visitingWindows.bestMonths[1]").value(11));

        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"openingHours\":null}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.openingHours").doesNotExist())
                .andExpect(jsonPath("$.data.visitingWindows.bestMonths[0]").value(10));   // untouched

        int audits = auditCount();
        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"openingHours\":\"9-5\"}")
                .andExpect(status().isUnprocessableEntity());
        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"visitingWindows\":[1,2]}")
                .andExpect(status().isUnprocessableEntity());
        assertThat(auditCount()).isEqualTo(audits);
    }

    // ---- boundary (site footprint) ------------------------------------------------------------------

    private static final String SQUARE = """
            {"type":"Polygon","coordinates":[[[105.9100,21.2100],[105.9150,21.2100],[105.9150,21.2150],\
            [105.9100,21.2150],[105.9100,21.2100]]]}""";

    private String boundaryType(UUID id) {
        return jdbc.queryForObject("SELECT GeometryType(boundary_geom) FROM destinations WHERE id = ?", String.class, id);
    }

    @Test
    void anAdminCanSetReplaceAndClearTheBoundaryWithoutChangingTheGeofence() throws Exception {
        String admin = adminToken();
        UUID id = createDraft(admin, "Ranh giới");

        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"boundary\":" + SQUARE + "}")
                .andExpect(status().isOk()).andExpect(MATCHES_SPEC)
                .andExpect(jsonPath("$.data.geofence.type").value("CIRCLE"))
                .andExpect(jsonPath("$.data.geofence.radiusMeters").value(120));
        assertThat(boundaryType(id)).isEqualTo("POLYGON");
        assertThat(jdbc.queryForObject("SELECT ST_SRID(boundary_geom) FROM destinations WHERE id = ?", Integer.class, id))
                .isEqualTo(4326);

        String multi = "{\"type\":\"MultiPolygon\",\"coordinates\":[[[[105.91,21.21],[105.92,21.21],[105.92,21.22],"
                + "[105.91,21.22],[105.91,21.21]]],[[[105.93,21.21],[105.94,21.21],[105.94,21.22],[105.93,21.22],"
                + "[105.93,21.21]]]]}";
        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"boundary\":" + multi + "}").andExpect(status().isOk());
        assertThat(boundaryType(id)).isEqualTo("MULTIPOLYGON");

        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"boundary\":null}").andExpect(status().isOk());
        assertThat(boundaryType(id)).isNull();
        assertThat(auditRows(id, "DESTINATION_UPDATE")).isEqualTo(3);
    }

    @Test
    void aBoundaryCanBeGivenWhenCreating() throws Exception {
        String admin = adminToken();
        String body = createBody(slug(), "Tạo có ranh giới").replaceFirst("\\}\\s*$", ",\"boundary\":" + SQUARE + "}");
        String response = send(admin, "POST", "/v1/admin/destinations", body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(boundaryType(UUID.fromString(json.readTree(response).at("/data/id").asText()))).isEqualTo("POLYGON");
    }

    @Test
    void anInvalidBoundaryIsRejectedAndNothingChanges() throws Exception {
        String admin = adminToken();
        UUID id = createDraft(admin, "Ranh giới sai");
        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"boundary\":" + SQUARE + "}").andExpect(status().isOk());
        int audits = auditCount();

        String bowtie = "{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[1,1],[1,0],[0,1],[0,0]]]}";   // self-intersecting
        String unclosed = "{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[1,0],[1,1],[0,1]]]}";
        String point = "{\"type\":\"Point\",\"coordinates\":[105.9,21.2]}";
        for (String bad : List.of(bowtie, unclosed, point, "\"text\"", "{\"type\":\"Polygon\"}")) {
            send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"boundary\":" + bad + "}")
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.details[0].field").value("boundary"));
        }
        assertThat(boundaryType(id)).isEqualTo("POLYGON");                       // the valid square is still there
        assertThat(auditCount()).isEqualTo(audits);
    }

    @Test
    void aPolygonGeofenceCannotLoseItsBoundary() throws Exception {
        String admin = adminToken();
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, boundary_geom, status, summary)
                VALUES (?, ?, 'Đa giác', 'Hoàn Kiếm', 'POLYGON',
                        ST_SetSRID(ST_GeomFromGeoJSON(?), 4326), 'DRAFT', 's')
                """, id, "poly-" + id, SQUARE);

        send(admin, "PATCH", "/v1/admin/destinations/" + id, "{\"boundary\":null}")
                .andExpect(status().isUnprocessableEntity());
        assertThat(boundaryType(id)).isEqualTo("POLYGON");
        // Switching it to the public CIRCLE shape in the same request makes clearing the footprint legal.
        send(admin, "PATCH", "/v1/admin/destinations/" + id, """
                {"boundary":null,"geofence":{"type":"CIRCLE","center":{"latitude":21.2,"longitude":105.9},
                 "radiusMeters":100}}""").andExpect(status().isOk());
    }
}
