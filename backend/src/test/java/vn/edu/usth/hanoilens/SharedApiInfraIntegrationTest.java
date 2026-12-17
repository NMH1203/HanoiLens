package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.IdempotencyService;
import vn.edu.usth.hanoilens.shared.RateLimitFilter;
import vn.edu.usth.hanoilens.shared.RequestIdFilter;

/**
 * PostgreSQL-backed integration tests for T46 shared API infrastructure:
 * Idempotency-Key replay, IDEMPOTENCY_KEY_REUSED (422), REQUEST_IN_PROGRESS (409 + Retry-After),
 * transaction rollback cleanup, X-Request-Id correlation, and RateLimit-* headers.
 */
class SharedApiInfraIntegrationTest extends IntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired IdempotencyService idempotency;

    private record RegisteredUser(UUID id, String accessToken) {
    }

    private RegisteredUser createUser() throws Exception {
        String email = "shared-t46-" + UUID.randomUUID() + "@hanoilens.test";
        String password = "StrongPassword123!";
        String regResp = mvc.perform(post("/v1/auth/register").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "displayName", "T46 Tester",
                                "email", email,
                                "password", password))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID userId = UUID.fromString(objectMapper.readTree(regResp).path("data").path("id").asText());

        String loginResp = mvc.perform(post("/v1/auth/login").with(freshClient())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = objectMapper.readTree(loginResp).path("data").path("accessToken").asText();
        return new RegisteredUser(userId, token);
    }

    @Test
    void idempotencyReplaysIdenticalRequestAndRejectsReusedKeyWithDifferentPayload() throws Exception {
        RegisteredUser userA = createUser();
        RegisteredUser userB = createUser();
        String key = "idem-replay-" + UUID.randomUUID();
        Map<String, String> payload = Map.of("operation", "create", "target", "alpha");

        AtomicInteger counter = new AtomicInteger();
        IdempotencyService.StoredResponse first = idempotency.execute(
                userA.id(), key, "POST", "/v1/test-cmd", payload,
                () -> new IdempotencyService.Result(201,
                        ApiResponse.of(Map.of("run", counter.incrementAndGet()))));

        assertThat(first.status()).isEqualTo(201);
        assertThat(first.body().path("data").path("run").asInt()).isEqualTo(1);

        // Replay with identical key and payload does NOT invoke the supplier again
        IdempotencyService.StoredResponse replay = idempotency.execute(
                userA.id(), key, "POST", "/v1/test-cmd", payload,
                () -> new IdempotencyService.Result(201,
                        ApiResponse.of(Map.of("run", counter.incrementAndGet()))));

        assertThat(replay.status()).isEqualTo(201);
        assertThat(replay.body()).isEqualTo(first.body());
        assertThat(counter.get()).isEqualTo(1);

        // Same key with a different payload -> 422 IDEMPOTENCY_KEY_REUSED
        assertThatThrownBy(() -> idempotency.execute(
                userA.id(), key, "POST", "/v1/test-cmd", Map.of("operation", "create", "target", "beta"),
                () -> new IdempotencyService.Result(201, ApiResponse.of(Map.of("run", 99)))))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.status().value()).isEqualTo(422);
                    assertThat(api.code()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
                });

        // Cross-user isolation: another user may use the same Idempotency-Key string independently
        IdempotencyService.StoredResponse otherUser = idempotency.execute(
                userB.id(), key, "POST", "/v1/test-cmd", Map.of("operation", "create", "target", "beta"),
                () -> new IdempotencyService.Result(200, ApiResponse.of(Map.of("owner", "userB"))));
        assertThat(otherUser.status()).isEqualTo(200);
        assertThat(otherUser.body().path("data").path("owner").asText()).isEqualTo("userB");
    }

    @Test
    void idempotencyDetectsInProgressRequestAndRollsBackFailedExecution() throws Exception {
        RegisteredUser user = createUser();
        String inProgressKey = "idem-inprog-" + UUID.randomUUID();
        Map<String, String> payload = Map.of("step", "running");

        // Compute canonical request hash matching IdempotencyService: "<method> <path>\n<json>"
        String canonical = "POST /v1/test-cmd\n" + objectMapper.writeValueAsString(payload);
        String hash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));

        jdbc.update("""
                INSERT INTO idempotency_keys
                    (user_id, idempotency_key, request_method, request_path, request_hash, status, created_at, expires_at)
                VALUES (?, ?, 'POST', '/v1/test-cmd', ?, 'IN_PROGRESS', now(), now() + interval '24 hours')
                """, user.id(), inProgressKey, hash);

        assertThatThrownBy(() -> idempotency.execute(
                user.id(), inProgressKey, "POST", "/v1/test-cmd", payload,
                () -> new IdempotencyService.Result(200, ApiResponse.of(Map.of("ok", true)))))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.status().value()).isEqualTo(409);
                    assertThat(api.code()).isEqualTo("REQUEST_IN_PROGRESS");
                    assertThat(api.retryAfterSeconds()).isEqualTo(IdempotencyService.DEFAULT_RETRY_AFTER_SECONDS);
                });

        // Failed action rolls back its IN_PROGRESS row so a retry can succeed cleanly
        String retryKey = "idem-rollback-" + UUID.randomUUID();
        assertThatThrownBy(() -> idempotency.execute(
                user.id(), retryKey, "POST", "/v1/test-cmd", payload,
                () -> {
                    throw ApiException.unprocessable("TEMP_FAILURE", "Simulated business failure.");
                }))
                .isInstanceOf(ApiException.class);

        IdempotencyService.StoredResponse recovered = idempotency.execute(
                user.id(), retryKey, "POST", "/v1/test-cmd", payload,
                () -> new IdempotencyService.Result(201, ApiResponse.of(Map.of("recovered", true))));
        assertThat(recovered.status()).isEqualTo(201);
        assertThat(recovered.body().path("data").path("recovered").asBoolean()).isTrue();
    }

    @Test
    void endpointsExposeRequestIdRateLimitHeadersAndSharedErrorSchema() throws Exception {
        RegisteredUser user = createUser();

        mvc.perform(get("/v1/destinations").header(RequestIdFilter.HEADER, "req_t46_check_01"))
                .andExpect(status().isOk())
                .andExpect(header().string(RequestIdFilter.HEADER, "req_t46_check_01"))
                .andExpect(header().exists(RateLimitFilter.HEADER_LIMIT))
                .andExpect(header().exists(RateLimitFilter.HEADER_REMAINING))
                .andExpect(header().exists(RateLimitFilter.HEADER_RESET))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.pagination.hasMore").isBoolean());

        String errBody = mvc.perform(get("/v1/destinations").param("cursor", "corrupted-cursor-token")
                        .header(RequestIdFilter.HEADER, "req_t46_err_02"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(RequestIdFilter.HEADER, "req_t46_err_02"))
                .andExpect(header().exists(RateLimitFilter.HEADER_LIMIT))
                .andExpect(jsonPath("$.error.code").value("INVALID_CURSOR"))
                .andExpect(jsonPath("$.error.requestId").value("req_t46_err_02"))
                .andReturn().getResponse().getContentAsString();

        JsonNode errJson = objectMapper.readTree(errBody);
        assertThat(errJson.has("data")).isFalse();

        // Authenticated /v1/me also carries RateLimit-* and X-Request-Id
        mvc.perform(get("/v1/me").header("Authorization", "Bearer " + user.accessToken()))
                .andExpect(status().isOk())
                .andExpect(header().exists(RequestIdFilter.HEADER))
                .andExpect(header().exists(RateLimitFilter.HEADER_LIMIT))
                .andExpect(header().exists(RateLimitFilter.HEADER_REMAINING));
    }
}
