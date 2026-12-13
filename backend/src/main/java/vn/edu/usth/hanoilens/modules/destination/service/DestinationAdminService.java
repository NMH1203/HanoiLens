package vn.edu.usth.hanoilens.modules.destination.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.dto.DestinationDtos.DestinationDetail;
import vn.edu.usth.hanoilens.modules.destination.repository.DestinationAdminRepository;
import vn.edu.usth.hanoilens.modules.destination.repository.DestinationAdminRepository.Row;
import vn.edu.usth.hanoilens.shared.AdminAuditLog;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.ErrorResponse.Detail;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Content management of destinations: create a DRAFT, correct it, publish it, take it back to DRAFT. Only an ADMIN reaches these
 * methods (SecurityConfig: {@code /v1/admin/**} needs ROLE_ADMIN). Every change writes an audit record in the
 * same transaction, so a rejected action (404, 409, 422) leaves neither a change nor an audit row.
 * <p>
 * Visibility: a destination is public only once PUBLISHED. The public read paths filter on that status; this
 * service is the only code that can change it, and it never exposes a DRAFT through a public endpoint.
 */
@Service
public class DestinationAdminService {

    static final Set<String> AREAS = Set.of("CENTRAL", "WEST", "NORTH", "OUTSKIRTS");
    static final Set<String> BEST_TIMES = Set.of("EARLY_MORNING", "MORNING", "AFTERNOON", "LATE_AFTERNOON",
            "EVENING");
    private static final Set<String> FIELDS = Set.of("slug", "name", "area", "district", "summary", "description",
            "architecture", "significance", "bestTime", "estimatedMinutes", "isFeatured", "geofence",
            "openingHours", "visitingWindows", "boundary");
    private static final List<String> REQUIRED_ON_CREATE = List.of("slug", "name", "area", "district", "summary",
            "geofence");
    private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");
    private static final int MAX_SLUG = 160;
    private static final int MAX_NAME = 200;
    private static final int MAX_DISTRICT = 100;
    private static final int MAX_SUMMARY = 1000;
    private static final int MAX_TEXT = 20_000;
    private static final int MAX_MINUTES = 24 * 60;
    private static final int MAX_RADIUS_M = 5000;
    private static final int MAX_JSON = 20_000;
    private static final int MAX_BOUNDARY_JSON = 200_000;
    private static final Set<String> BOUNDARY_TYPES = Set.of("Polygon", "MultiPolygon");

    /** Validated column values (column name to value) and the API field names they came from. */
    private record Parsed(Map<String, Object> columns, List<String> fields) {
    }

    private final DestinationAdminRepository repository;
    private final DestinationService destinations;
    private final AdminAuditLog audit;

    DestinationAdminService(DestinationAdminRepository repository, DestinationService destinations,
            AdminAuditLog audit) {
        this.repository = repository;
        this.destinations = destinations;
        this.audit = audit;
    }

    /** Creates a DRAFT. It is invisible to every public endpoint until {@link #publish} succeeds. */
    @Transactional
    public DestinationDetail create(UUID adminId, JsonNode body) {
        Parsed parsed = parse(body, true);
        checkBoundary(parsed.columns(), "CIRCLE");
        UUID id = Ids.newId();
        try {
            repository.insertDraft(id, parsed.columns());
        } catch (DuplicateKeyException ex) {
            throw slugTaken();
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("slug", parsed.columns().get("slug"));
        details.put("fields", parsed.fields());
        audit.record(adminId, "DESTINATION_CREATE", "DESTINATION", id, details);
        return destinations.detailForAdmin(id);
    }

    /** Changes only the fields present in the body. Allowed in any status; a PUBLISHED one must stay complete. */
    @Transactional
    public DestinationDetail update(UUID adminId, UUID id, JsonNode body) {
        Row current = repository.lock(id).orElseThrow(DestinationAdminService::notFound);
        Parsed parsed = parse(body, false);
        Map<String, Object> columns = parsed.columns();
        checkBoundary(columns, current.geofenceType());

        if ("PUBLISHED".equals(current.status())) {
            requirePublishable(
                    columns.containsKey("area") ? (String) columns.get("area") : current.area(),
                    columns.containsKey("summary") ? (String) columns.get("summary") : current.summary(),
                    columns.containsKey("history_text") ? (String) columns.get("history_text")
                            : current.historyText());
        }
        try {
            repository.update(id, columns);
        } catch (DuplicateKeyException ex) {
            throw slugTaken();
        }
        audit.record(adminId, "DESTINATION_UPDATE", "DESTINATION", id, Map.of("fields", parsed.fields()));
        return destinations.detailForAdmin(id);
    }

    /** DRAFT to PUBLISHED, once the content is complete. Publishing twice is a 409. */
    @Transactional
    public DestinationDetail publish(UUID adminId, UUID id) {
        Row current = repository.lock(id).orElseThrow(DestinationAdminService::notFound);
        if (!"DRAFT".equals(current.status())) {
            throw ApiException.conflict("INVALID_DESTINATION_STATE", "Only a draft destination can be published.");
        }
        requirePublishable(current.area(), current.summary(), current.historyText());
        repository.publish(id);
        audit.record(adminId, "DESTINATION_PUBLISH", "DESTINATION", id, Map.of("from", "DRAFT", "to", "PUBLISHED"));
        return destinations.detailForAdmin(id);
    }

    /**
     * PUBLISHED back to DRAFT: the destination disappears from every public endpoint at once. Its landmarks,
     * visits and arrival checks are kept, so publishing it again restores it.
     */
    @Transactional
    public DestinationDetail unpublish(UUID adminId, UUID id) {
        Row current = repository.lock(id).orElseThrow(DestinationAdminService::notFound);
        if (!"PUBLISHED".equals(current.status())) {
            throw ApiException.conflict("INVALID_DESTINATION_STATE", "Only a published destination can be unpublished.");
        }
        repository.unpublish(id);
        audit.record(adminId, "DESTINATION_UNPUBLISH", "DESTINATION", id, Map.of("from", "PUBLISHED", "to", "DRAFT"));
        return destinations.detailForAdmin(id);
    }

    // ---- publish rule -------------------------------------------------------------------------------

    /** The geofence is complete by construction (DB check); the content fields are what an admin can leave out. */
    private static void requirePublishable(String area, String summary, String description) {
        List<Detail> missing = new ArrayList<>();
        if (area == null) {
            missing.add(new Detail("area", "Required before publishing."));
        }
        if (summary == null || summary.isBlank()) {
            missing.add(new Detail("summary", "Required before publishing."));
        }
        if (description == null || description.isBlank()) {
            missing.add(new Detail("description", "Required before publishing."));
        }
        if (!missing.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "DESTINATION_INCOMPLETE",
                    "The destination is missing content required for publishing.", missing);
        }
    }

    // ---- request parsing ----------------------------------------------------------------------------

    /**
     * The body is read as a tree so "field absent" (leave unchanged) and "field null" (clear it) stay
     * distinguishable. Unknown fields are rejected: {@code status}, {@code id} and timestamps are never writable.
     */
    private static Parsed parse(JsonNode body, boolean creating) {
        if (body == null || !body.isObject()) {
            throw ApiException.invalidField("body", "A JSON object is required.");
        }
        if (!creating && body.isEmpty()) {
            throw ApiException.invalidField("body", "At least one field to change is required.");
        }
        for (Iterator<String> names = body.fieldNames(); names.hasNext();) {
            String name = names.next();
            if (!FIELDS.contains(name)) {
                throw ApiException.invalidField(name, "Unknown or read-only field.");
            }
        }
        if (creating) {
            List<Detail> missing = REQUIRED_ON_CREATE.stream()
                    .filter(f -> !body.hasNonNull(f))
                    .map(f -> new Detail(f, "Required."))
                    .toList();
            if (!missing.isEmpty()) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR",
                        "The request contains invalid fields.", missing);
            }
        }

        Map<String, Object> columns = new LinkedHashMap<>();
        List<String> fields = new ArrayList<>();

        if (body.has("slug")) {
            String slug = text(body, "slug", false, MAX_SLUG);
            if (!SLUG.matcher(slug).matches()) {
                throw ApiException.invalidField("slug", "Use lowercase letters, digits and single hyphens.");
            }
            put(columns, fields, "slug", "slug", slug);
        }
        if (body.has("name")) {
            put(columns, fields, "name", "name", text(body, "name", false, MAX_NAME));
        }
        if (body.has("area")) {
            String area = text(body, "area", false, 16);
            if (!AREAS.contains(area)) {
                throw ApiException.invalidField("area", "Must be one of " + AREAS + ".");
            }
            put(columns, fields, "area", "area", area);
        }
        if (body.has("district")) {
            put(columns, fields, "district", "district", text(body, "district", false, MAX_DISTRICT));
        }
        if (body.has("summary")) {
            put(columns, fields, "summary", "summary", text(body, "summary", false, MAX_SUMMARY));
        }
        if (body.has("description")) {
            put(columns, fields, "description", "history_text", text(body, "description", true, MAX_TEXT));
        }
        if (body.has("architecture")) {
            put(columns, fields, "architecture", "architecture_text", text(body, "architecture", true, MAX_TEXT));
        }
        if (body.has("significance")) {
            put(columns, fields, "significance", "significance_text", text(body, "significance", true, MAX_TEXT));
        }
        if (body.has("bestTime")) {
            String bestTime = text(body, "bestTime", true, 24);
            if (bestTime != null && !BEST_TIMES.contains(bestTime)) {
                throw ApiException.invalidField("bestTime", "Must be one of " + BEST_TIMES + ".");
            }
            put(columns, fields, "bestTime", "best_time", bestTime);
        }
        if (body.has("estimatedMinutes")) {
            JsonNode v = body.get("estimatedMinutes");
            Integer minutes = null;
            if (!v.isNull()) {
                if (!v.isIntegralNumber() || !v.canConvertToInt() || v.asInt() < 1 || v.asInt() > MAX_MINUTES) {
                    throw ApiException.invalidField("estimatedMinutes", "Must be a whole number from 1 to "
                            + MAX_MINUTES + ".");
                }
                minutes = v.asInt();
            }
            put(columns, fields, "estimatedMinutes", "estimated_minutes", minutes);
        }
        if (body.has("isFeatured")) {
            JsonNode v = body.get("isFeatured");
            if (!v.isBoolean()) {
                throw ApiException.invalidField("isFeatured", "Must be true or false.");
            }
            put(columns, fields, "isFeatured", "is_featured", v.asBoolean());
        }
        if (body.has("openingHours")) {
            put(columns, fields, "openingHours", "opening_hours", jsonObject(body, "openingHours"));
        }
        if (body.has("visitingWindows")) {
            put(columns, fields, "visitingWindows", "visiting_windows", jsonObject(body, "visitingWindows"));
        }
        if (body.has("boundary")) {
            put(columns, fields, "boundary", "boundary_geom", boundary(body.get("boundary")));
        }
        if (body.has("geofence")) {
            parseGeofence(body.get("geofence"), columns);
            fields.add("geofence");
        }
        return new Parsed(columns, fields);
    }

    /** A free-form JSON object (opening hours, visiting windows) stored as JSONB; null clears it. */
    private static String jsonObject(JsonNode body, String field) {
        JsonNode v = body.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        if (!v.isObject()) {
            throw ApiException.invalidField(field, "Must be a JSON object or null.");
        }
        String json = v.toString();
        if (json.length() > MAX_JSON) {
            throw ApiException.invalidField(field, "Must be at most " + MAX_JSON + " characters.");
        }
        return json;
    }

    /**
     * The site footprint as a GeoJSON Polygon or MultiPolygon in lon/lat (SRID 4326); null clears it. This is
     * only a first structural check: {@link #checkBoundary} asks PostGIS whether the shape is valid.
     */
    private static String boundary(JsonNode g) {
        if (g == null || g.isNull()) {
            return null;
        }
        if (!g.isObject() || !g.hasNonNull("type") || !g.get("type").isTextual()
                || !BOUNDARY_TYPES.contains(g.get("type").asText())
                || !g.hasNonNull("coordinates") || !g.get("coordinates").isArray()) {
            throw ApiException.invalidField("boundary",
                    "Must be a GeoJSON Polygon or MultiPolygon with coordinates (longitude, latitude), or null.");
        }
        String json = g.toString();
        if (json.length() > MAX_BOUNDARY_JSON) {
            throw ApiException.invalidField("boundary", "Must be at most " + MAX_BOUNDARY_JSON + " characters.");
        }
        return json;
    }

    /**
     * Rules that need the database. The geometry is parsed by PostGIS last, because a parse failure aborts the
     * transaction (the exception below then rolls everything back anyway).
     */
    private void checkBoundary(Map<String, Object> columns, String geofenceType) {
        if (!columns.containsKey("boundary_geom")) {
            return;
        }
        String effectiveType = columns.containsKey("geofence_type") ? (String) columns.get("geofence_type")
                : geofenceType;
        String geoJson = (String) columns.get("boundary_geom");
        if (geoJson == null) {
            if ("POLYGON".equals(effectiveType)) {
                throw ApiException.invalidField("boundary", "Required while the geofence is a polygon.");
            }
            return;
        }
        if (!repository.isValidBoundary(geoJson)) {
            throw ApiException.invalidField("boundary",
                    "Not a valid, non-empty polygon (check ring closure, self-intersections and coordinate order).");
        }
    }

    /** The public contract only has CIRCLE geofences (openapi Geofence); a PATCH replaces the whole circle. */
    private static void parseGeofence(JsonNode g, Map<String, Object> columns) {
        if (g == null || !g.isObject()) {
            throw ApiException.invalidField("geofence", "Must be an object.");
        }
        for (Iterator<String> names = g.fieldNames(); names.hasNext();) {
            String name = names.next();
            if (!Set.of("type", "center", "radiusMeters").contains(name)) {
                throw ApiException.invalidField("geofence." + name, "Unknown field.");
            }
        }
        JsonNode type = g.get("type");
        if (type == null || !type.isTextual() || !"CIRCLE".equals(type.asText())) {
            throw ApiException.invalidField("geofence.type", "Only CIRCLE is supported.");
        }
        JsonNode center = g.get("center");
        if (center == null || !center.isObject()) {
            throw ApiException.invalidField("geofence.center", "Required.");
        }
        BigDecimal lat = coordinate(center, "latitude", 90);
        BigDecimal lng = coordinate(center, "longitude", 180);
        JsonNode radius = g.get("radiusMeters");
        if (radius == null || !radius.isIntegralNumber() || !radius.canConvertToInt() || radius.asInt() < 1
                || radius.asInt() > MAX_RADIUS_M) {
            throw ApiException.invalidField("geofence.radiusMeters",
                    "Must be a whole number from 1 to " + MAX_RADIUS_M + ".");
        }
        columns.put("geofence_type", "CIRCLE");
        columns.put("center_lat", lat);
        columns.put("center_lng", lng);
        columns.put("radius_m", radius.asInt());
    }

    private static BigDecimal coordinate(JsonNode center, String name, int limit) {
        JsonNode v = center.get(name);
        String field = "geofence.center." + name;
        if (v == null || !v.isNumber()) {
            throw ApiException.invalidField(field, "Must be a number.");
        }
        BigDecimal value = v.decimalValue();
        if (value.abs().compareTo(BigDecimal.valueOf(limit)) > 0) {
            throw ApiException.invalidField(field, "Must be between -" + limit + " and " + limit + ".");
        }
        return value.setScale(6, RoundingMode.HALF_UP);          // destinations.center_* is NUMERIC(9, 6)
    }

    /** Trimmed text. A blank value is an error when required and clears the field when nullable. */
    private static String text(JsonNode body, String field, boolean nullable, int max) {
        JsonNode v = body.get(field);
        if (v == null || v.isNull()) {
            if (nullable) {
                return null;
            }
            throw ApiException.invalidField(field, "Must not be null.");
        }
        if (!v.isTextual()) {
            throw ApiException.invalidField(field, "Must be a string.");
        }
        String trimmed = v.asText().strip();
        if (trimmed.isEmpty()) {
            if (nullable) {
                return null;
            }
            throw ApiException.invalidField(field, "Must not be blank.");
        }
        if (trimmed.length() > max) {
            throw ApiException.invalidField(field, "Must be at most " + max + " characters.");
        }
        return trimmed;
    }

    private static void put(Map<String, Object> columns, List<String> fields, String field, String column,
            Object value) {
        columns.put(column, value);
        fields.add(field);
    }

    private static ApiException notFound() {
        return ApiException.notFound("Destination not found.");
    }

    private static ApiException slugTaken() {
        return ApiException.conflict("SLUG_TAKEN", "Another destination already uses this slug.");
    }
}
