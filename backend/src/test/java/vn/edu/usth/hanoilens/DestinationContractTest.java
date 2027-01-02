package vn.edu.usth.hanoilens;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;

/**
 * Contract tests: real responses of the public catalogue endpoints are validated against
 * {@code backend/openapi.yaml} (status code, headers, JSON schema) on the V9 seed.
 * <ul>
 *   <li>GET /destinations</li>
 *   <li>GET /destinations/{destinationId}</li>
 *   <li>GET /destinations/{destinationId}/landmarks</li>
 *   <li>GET /landmarks/{landmarkId}</li>
 * </ul>
 */
class DestinationContractTest extends IntegrationTestBase {

    private static final String VAN_MIEU = "0193b6a0-0000-7000-8000-000000000001";
    private static final String KHUE_VAN_CAC = "0193b6a0-0001-7000-8000-000001000003";

    /** Surefire runs from the module directory (backend/). */
    private static final ResultMatcher MATCHES_SPEC =
            openApi().isValid(Path.of("openapi.yaml").toAbsolutePath().toUri().toString());

    @Autowired
    MockMvc mvc;

    // ---- GET /destinations -------------------------------------------------------------------------

    // Other integration tests insert partial destinations (no area, best time, ...) into the shared database.
    // Spec-validated lists are therefore filtered by `area`, which only the V9 seed fills in completely.

    @Test
    void listDestinationsMatchesSpec() throws Exception {
        for (String area : new String[] {"CENTRAL", "WEST", "NORTH", "OUTSKIRTS"}) {
            mvc.perform(get("/v1/destinations").param("area", area).param("limit", "50"))
                    .andExpect(status().isOk())
                    .andExpect(MATCHES_SPEC);
        }
    }

    @Test
    void seedHasThreeFlagshipDestinations() throws Exception {
        // Other integration tests insert additional PUBLISHED destinations into the shared DB.
        mvc.perform(get("/v1/destinations").param("limit", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(3)));
        for (String slug : new String[] {
                "van-mieu-quoc-tu-giam", "hoang-thanh-thang-long", "ho-hoan-kiem-den-ngoc-son"}) {
            mvc.perform(get("/v1/destinations").param("search", slug).param("limit", "50"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[?(@.slug=='" + slug + "')]").isNotEmpty());
        }
    }

    @Test
    void listDestinationsWithFiltersAndSortMatchesSpec() throws Exception {
        mvc.perform(get("/v1/destinations").param("area", "CENTRAL").param("district", "Ba Đình")
                        .param("isFeatured", "true").param("sort", "NAME").param("limit", "5"))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC);
        mvc.perform(get("/v1/destinations").param("area", "CENTRAL").param("search", "Văn Miếu")
                        .param("sort", "NEWEST"))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC)
                .andExpect(jsonPath("$.data[?(@.id=='" + VAN_MIEU + "')]").isNotEmpty());
    }

    @Test
    void searchSupportsDiacriticInsensitiveVietnameseDistrictAndLandmarkNames() throws Exception {
        // Use limit=50 and a seeded landmark unique to Văn Miếu so temporary rows from other tests cannot push it off page 1.
        mvc.perform(get("/v1/destinations").param("search", "van mieu").param("limit", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + VAN_MIEU + "')]").isNotEmpty());
        mvc.perform(get("/v1/destinations").param("search", "dai thanh mon").param("limit", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + VAN_MIEU + "')]").isNotEmpty());
        mvc.perform(get("/v1/destinations").param("search", "ba dinh").param("limit", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='0193b6a0-0000-7000-8000-000000000002')]").isNotEmpty());
    }

    @Test
    void listDestinationsPaginationMatchesSpec() throws Exception {
        mvc.perform(get("/v1/destinations").param("area", "CENTRAL").param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC)
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.pagination.hasMore").value(true))
                .andExpect(jsonPath("$.pagination.nextCursor").isNotEmpty());
    }

    @Test
    void listDestinationsRejectsInvalidParametersWithSpecifiedError() throws Exception {
        // openapi.yaml: area and sort are enums, limit is 1..50, answered with the shared ErrorResponse (400).
        // The requests themselves violate the spec, so only the error body is asserted (not request validity).
        mvc.perform(get("/v1/destinations").param("area", "MARS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_AREA"))
                .andExpect(jsonPath("$.error.requestId").isNotEmpty());
        mvc.perform(get("/v1/destinations").param("limit", "51"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_LIMIT"));
        mvc.perform(get("/v1/destinations").param("sort", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_SORT"));
    }

    // ---- GET /destinations/{destinationId} ---------------------------------------------------------

    @Test
    void destinationDetailMatchesSpec() throws Exception {
        mvc.perform(get("/v1/destinations/" + VAN_MIEU))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC)
                .andExpect(jsonPath("$.data.id").value(VAN_MIEU))
                .andExpect(jsonPath("$.data.geofence.type").value("CIRCLE"))
                .andExpect(jsonPath("$.data.geofence.radiusMeters").value(250));
    }

    @Test
    void destinationDetailOfMultiPolygonSiteMatchesSpec() throws Exception {
        // Hoàng thành Thăng Long has a MULTIPOLYGON boundary; the API still exposes a CIRCLE geofence.
        mvc.perform(get("/v1/destinations/0193b6a0-0000-7000-8000-000000000002"))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC);
    }

    @Test
    void destinationDetailNotFoundMatchesSpec() throws Exception {
        mvc.perform(get("/v1/destinations/" + UUID.randomUUID()))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);
        mvc.perform(get("/v1/destinations/not-a-uuid"))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);
    }

    // ---- GET /destinations/{destinationId}/landmarks -----------------------------------------------

    @Test
    void destinationLandmarksMatchesSpec() throws Exception {
        // LandmarkPage requires both `data` and `pagination`.
        mvc.perform(get("/v1/destinations/" + VAN_MIEU + "/landmarks"))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC)
                .andExpect(jsonPath("$.data.length()").value(12)) // 8 from V9 + 3 from V12 + 1 from V30
                .andExpect(jsonPath("$.pagination.hasMore").value(false));
    }

    @Test
    void destinationLandmarksPaginationMatchesSpec() throws Exception {
        mvc.perform(get("/v1/destinations/" + VAN_MIEU + "/landmarks").param("limit", "3"))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC)
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.pagination.hasMore").value(true))
                .andExpect(jsonPath("$.pagination.nextCursor").isNotEmpty());
    }

    @Test
    void destinationLandmarksNotFoundMatchesSpec() throws Exception {
        mvc.perform(get("/v1/destinations/" + UUID.randomUUID() + "/landmarks"))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);
    }

    // ---- GET /landmarks/{landmarkId} ---------------------------------------------------------------

    @Test
    void landmarkDetailMatchesSpec() throws Exception {
        mvc.perform(get("/v1/landmarks/" + KHUE_VAN_CAC))
                .andExpect(status().isOk())
                .andExpect(MATCHES_SPEC)
                .andExpect(jsonPath("$.data.id").value(KHUE_VAN_CAC))
                .andExpect(jsonPath("$.data.destinationId").value(VAN_MIEU))
                .andExpect(jsonPath("$.data.destination.id").value(VAN_MIEU));
    }

    @Test
    void landmarkDetailNotFoundMatchesSpec() throws Exception {
        mvc.perform(get("/v1/landmarks/" + UUID.randomUUID()))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);
        mvc.perform(get("/v1/landmarks/not-a-uuid"))
                .andExpect(status().isNotFound()).andExpect(MATCHES_SPEC);
    }
}