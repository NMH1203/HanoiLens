package vn.edu.usth.hanoilens.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unit and standalone MockMvc tests for shared API infrastructure (T46):
 * envelopes, GlobalExceptionHandler, X-Request-Id, Cursors, Idempotency-Key, and RateLimit-* headers.
 */
class SharedApiInfraUnitTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    record SamplePayload(@NotBlank(message = "name is required") String name) {
    }

    @RestController
    @RequestMapping("/v1")
    static class ProbeController {

        @GetMapping("/probe/ok")
        ApiResponse<Map<String, String>> ok() {
            return ApiResponse.of(Map.of("status", "ok"));
        }

        @GetMapping("/probe/paged")
        PagedResponse<String> paged(@RequestParam(required = false) String cursor,
                @RequestParam(required = false) Integer limit) {
            int resolved = Cursors.limit(limit);
            int offset = Cursors.decodeOffset(cursor);
            return new PagedResponse<>(List.of("item-" + offset + "-" + resolved),
                    new PagedResponse.Pagination(Cursors.encodeOffset(offset + resolved), true));
        }

        @PostMapping("/probe/validate")
        ApiResponse<String> validate(@Valid @RequestBody SamplePayload body,
                @RequestHeader(IdempotencyService.HEADER) String key) {
            return ApiResponse.of(body.name() + ":" + key);
        }

        @PostMapping("/probe/in-progress")
        ApiResponse<String> inProgress() {
            throw ApiException.conflictWithRetryAfter("REQUEST_IN_PROGRESS",
                    "An identical request is already in progress.", 2);
        }

        @GetMapping("/probe/crash")
        ApiResponse<String> crash() {
            throw new IllegalStateException("SELECT * FROM users WHERE lat=21.028511 AND token='secret'");
        }

        /** Matches GET /destinations in openapi.yaml (server base /v1) to verify RateLimit-* headers pass spec validation. */
        @GetMapping("/destinations")
        PagedResponse<Map<String, Object>> openApiDestinations() {
            Map<String, Object> summary = Map.of(
                    "id", "dst_01",
                    "slug", "van-mieu",
                    "name", "Van Mieu",
                    "area", "CENTRAL",
                    "district", "Dong Da",
                    "summary", "Temple of Literature"
            );
            return new PagedResponse<>(List.of(summary), new PagedResponse.Pagination(null, false));
        }
    }

    private MockMvc buildMvc(RateLimitProperties rateLimitProps) {
        RateLimitService rateLimits = new RateLimitService(rateLimitProps);
        return MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .addFilters(new RequestIdFilter(), new RateLimitFilter(rateLimits, mapper))
                .build();
    }

    @Test
    void requestIdEchoesSafeClientHeaderAndReplacesUnsafeOnes() throws Exception {
        MockMvc mvc = buildMvc(RateLimitProperties.defaults());

        mvc.perform(get("/v1/probe/ok").header(RequestIdFilter.HEADER, "client_req-123"))
                .andExpect(status().isOk())
                .andExpect(header().string(RequestIdFilter.HEADER, "client_req-123"))
                .andExpect(jsonPath("$.data.status").value("ok"));

        // Malicious / malformed X-Request-Id with spaces or CRLF characters is replaced
        String generated = mvc.perform(get("/v1/probe/ok").header(RequestIdFilter.HEADER, "bad id\r\ninjected"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader(RequestIdFilter.HEADER);
        assertThat(generated).startsWith("req_").hasSizeGreaterThan(10);
    }

    @Test
    void globalExceptionHandlerProducesSharedErrorEnvelopeWithoutLeakingInternals() throws Exception {
        MockMvc mvc = buildMvc(RateLimitProperties.defaults());

        // Validation error -> 422 VALIDATION_ERROR with field details and correlated requestId
        mvc.perform(post("/v1/probe/validate")
                        .header(RequestIdFilter.HEADER, "req_val_01")
                        .header(IdempotencyService.HEADER, "idem-key-12345")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.requestId").value("req_val_01"))
                .andExpect(jsonPath("$.error.details[0].field").value("name"));

        // Missing Idempotency-Key -> 400 IDEMPOTENCY_KEY_REQUIRED
        mvc.perform(post("/v1/probe/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Temple\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REQUIRED"));

        // REQUEST_IN_PROGRESS -> 409 with Retry-After header
        mvc.perform(post("/v1/probe/in-progress"))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "2"))
                .andExpect(jsonPath("$.error.code").value("REQUEST_IN_PROGRESS"));

        // Unexpected runtime exception -> 500 INTERNAL_ERROR without leaking SQL, coordinates or tokens
        String body = mvc.perform(get("/v1/probe/crash"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.error.requestId").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("21.028511").doesNotContain("secret").doesNotContain("SELECT");
    }

    @Test
    void cursorHelpersValidateLimitsAndOpaqueTokens() {
        assertThat(Cursors.limit(null)).isEqualTo(20);
        assertThat(Cursors.limit(1)).isEqualTo(1);
        assertThat(Cursors.limit(50)).isEqualTo(50);
        assertThatThrownBy(() -> Cursors.limit(0))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo("INVALID_LIMIT");
        assertThatThrownBy(() -> Cursors.limit(51))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo("INVALID_LIMIT");

        String offsetCursor = Cursors.encodeOffset(40);
        assertThat(Cursors.decodeOffset(offsetCursor)).isEqualTo(40);
        assertThat(Cursors.decodeOffset(null)).isZero();

        Instant ts = Instant.parse("2026-11-15T09:30:00Z");
        UUID id = UUID.randomUUID();
        String keysetCursor = Cursors.encodeKeyset(ts, id);
        Cursors.Keyset decoded = Cursors.decodeKeyset(keysetCursor);
        assertThat(decoded).isEqualTo(new Cursors.Keyset(ts, id));

        // Cross-type or tampered cursors fail with 400 INVALID_CURSOR
        assertThatThrownBy(() -> Cursors.decodeKeyset(offsetCursor))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo("INVALID_CURSOR");
        assertThatThrownBy(() -> Cursors.decodeOffset("not-base64-$$$"))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo("INVALID_CURSOR");
    }

    @Test
    void idempotencyServiceHandlesExecutionReplayReuseAndInProgress() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        IdempotencyService service = new IdempotencyService(jdbc, mapper);
        UUID userId = UUID.randomUUID();
        String key = "visit-start-0001";

        // 1. Missing or invalid key rejected before DB call
        assertThatThrownBy(() -> service.execute(userId, " ", "POST", "/v1/visits", Map.of("a", 1),
                () -> new IdempotencyService.Result(201, Map.of())))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo("IDEMPOTENCY_KEY_REQUIRED");

        assertThatThrownBy(() -> service.execute(userId, "short", "POST", "/v1/visits", Map.of("a", 1),
                () -> new IdempotencyService.Result(201, Map.of())))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo("IDEMPOTENCY_KEY_INVALID");

        // 2. First execution inserts row (inserted = 1) and stores result
        AtomicReference<String> capturedHash = new AtomicReference<>();
        when(jdbc.update(anyString(), eq(userId), eq(key), eq("POST"), eq("/v1/visits"), anyString()))
                .thenAnswer(inv -> {
                    capturedHash.set(inv.getArgument(5, String.class));
                    return 1;
                });

        AtomicInteger executions = new AtomicInteger();
        IdempotencyService.StoredResponse first = service.execute(userId, key, "POST", "/v1/visits",
                Map.of("destinationId", "dst_1"), () -> {
                    executions.incrementAndGet();
                    return new IdempotencyService.Result(201, ApiResponse.of(Map.of("id", "vis_1")));
                });
        assertThat(first.status()).isEqualTo(201);
        assertThat(first.body().path("data").path("id").asText()).isEqualTo("vis_1");
        assertThat(executions.get()).isEqualTo(1);

        // 3. Replay: conflict on insert (inserted = 0), matching hash, status COMPLETED -> replays without running action
        when(jdbc.update(anyString(), eq(userId), eq(key), eq("POST"), eq("/v1/visits"), anyString())).thenReturn(0);
        when(jdbc.queryForList(anyString(), eq(userId), eq(key))).thenReturn(List.of(Map.of(
                "request_hash", capturedHash.get(),
                "status", "COMPLETED",
                "response_status", 201,
                "response_body", "{\"data\":{\"id\":\"vis_1\"}}"
        )));

        @SuppressWarnings("unchecked")
        java.util.function.Supplier<IdempotencyService.Result> shouldNotRun = mock(java.util.function.Supplier.class);
        IdempotencyService.StoredResponse replayed = service.execute(userId, key, "POST", "/v1/visits",
                Map.of("destinationId", "dst_1"), shouldNotRun);
        assertThat(replayed.status()).isEqualTo(201);
        assertThat(replayed.body().path("data").path("id").asText()).isEqualTo("vis_1");
        verify(shouldNotRun, never()).get();

        // 4. IDEMPOTENCY_KEY_REUSED: same key with different payload -> 422
        assertThatThrownBy(() -> service.execute(userId, key, "POST", "/v1/visits",
                Map.of("destinationId", "dst_OTHER"), shouldNotRun))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.status().value()).isEqualTo(422);
                    assertThat(apiEx.code()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
                });

        // 5. REQUEST_IN_PROGRESS: same key & hash while status = IN_PROGRESS -> 409 with Retry-After
        when(jdbc.queryForList(anyString(), eq(userId), eq(key))).thenReturn(List.of(Map.of(
                "request_hash", capturedHash.get(),
                "status", "IN_PROGRESS"
        )));
        assertThatThrownBy(() -> service.execute(userId, key, "POST", "/v1/visits",
                Map.of("destinationId", "dst_1"), shouldNotRun))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.status().value()).isEqualTo(409);
                    assertThat(apiEx.code()).isEqualTo("REQUEST_IN_PROGRESS");
                    assertThat(apiEx.retryAfterSeconds()).isEqualTo(IdempotencyService.DEFAULT_RETRY_AFTER_SECONDS);
                });
    }

    @Test
    void rateLimitFilterEmitsHeadersEnforcesQuotasAndMatchesOpenApiSpec() throws Exception {
        assertThat(RateLimitGroup.resolve("/v1/destinations")).isEqualTo(RateLimitGroup.PUBLIC_DISCOVERY);
        assertThat(RateLimitGroup.resolve("/v1/destinations/nearby")).isEqualTo(RateLimitGroup.LOCATION);
        assertThat(RateLimitGroup.resolve("/v1/destinations/123/arrival-checks")).isEqualTo(RateLimitGroup.LOCATION);
        assertThat(RateLimitGroup.resolve("/v1/media/uploads")).isEqualTo(RateLimitGroup.MEDIA);
        assertThat(RateLimitGroup.resolve("/v1/ai/qa")).isEqualTo(RateLimitGroup.AI_INFERENCE);
        assertThat(RateLimitGroup.resolve("/v1/auth/login")).isEqualTo(RateLimitGroup.AUTHENTICATION);
        assertThat(RateLimitGroup.resolve("/v1/admin/events")).isEqualTo(RateLimitGroup.ADMINISTRATION);

        // Deterministic sliding-window test with fixed clock
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-14T10:00:00Z"));
        Clock testClock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };
        RateLimitProperties strictProps = new RateLimitProperties(true, Duration.ofSeconds(60), 2, 2, 2, 1, 2, 2);
        RateLimitService limiter = new RateLimitService(strictProps, testClock);

        RateLimitService.Decision d1 = limiter.tryAcquire(RateLimitGroup.AI_INFERENCE, "user:u1");
        assertThat(d1.allowed()).isTrue();
        assertThat(d1.limit()).isEqualTo(1);
        assertThat(d1.remaining()).isZero();

        RateLimitService.Decision d2 = limiter.tryAcquire(RateLimitGroup.AI_INFERENCE, "user:u1");
        assertThat(d2.allowed()).isFalse();
        assertThat(d2.remaining()).isZero();
        assertThat(d2.resetSeconds()).isGreaterThanOrEqualTo(1L);

        // Advance past window -> budget resets
        now.set(now.get().plusSeconds(61));
        assertThat(limiter.tryAcquire(RateLimitGroup.AI_INFERENCE, "user:u1").allowed()).isTrue();

        // End-to-end MockMvc + OpenAPI 3.0 validator check on /v1/destinations (200 and 429)
        String specUri = Paths.get("openapi.yaml").toAbsolutePath().toUri().toString();
        OpenApiInteractionValidator validator = OpenApiInteractionValidator.createForSpecificationUrl(specUri)
                .withBasePathOverride("/v1")
                .build();
        ResultMatcher matchesSpec = OpenApiValidationMatchers.openApi().isValid(validator);

        MockMvc mvc = buildMvc(new RateLimitProperties(true, Duration.ofSeconds(60), 2, 2, 2, 2, 2, 2));

        mvc.perform(get("/v1/destinations"))
                .andExpect(status().isOk())
                .andExpect(header().string(RateLimitFilter.HEADER_LIMIT, "2"))
                .andExpect(header().string(RateLimitFilter.HEADER_REMAINING, "1"))
                .andExpect(header().exists(RateLimitFilter.HEADER_RESET))
                .andExpect(matchesSpec);

        mvc.perform(get("/v1/destinations"))
                .andExpect(status().isOk())
                .andExpect(header().string(RateLimitFilter.HEADER_REMAINING, "0"))
                .andExpect(matchesSpec);

        // 3rd call exceeds limit -> 429 RATE_LIMITED with Retry-After + X-Request-Id, matching OpenAPI TooManyRequests
        mvc.perform(get("/v1/destinations"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(RateLimitFilter.HEADER_REMAINING, "0"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(header().exists(RequestIdFilter.HEADER))
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"))
                .andExpect(matchesSpec);
    }
}
