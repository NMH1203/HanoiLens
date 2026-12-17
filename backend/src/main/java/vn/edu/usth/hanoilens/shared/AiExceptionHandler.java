package vn.edu.usth.hanoilens.shared;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Translates AI runtime unavailability (503) and AI rate-limit exhaustion (429) into the shared
 * {@link ErrorResponse} envelope with mandatory {@code Retry-After} and {@code RateLimit-*} headers.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(AiExceptionHandler.class);

    @ExceptionHandler(AiGatewayException.class)
    ResponseEntity<ErrorResponse> handleGateway(AiGatewayException ex) {
        ensureRequestId();
        log.warn("AI runtime unavailable [{}]", MDC.get(RequestIdFilter.MDC_KEY));
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.retryAfterSeconds()))
                .body(ErrorResponse.of("AI_UNAVAILABLE",
                        "AI assistant is temporarily unavailable. Static heritage content remains accessible.",
                        List.of()));
    }

    @ExceptionHandler(AiRateLimiter.ExceededException.class)
    ResponseEntity<ErrorResponse> handleRateLimit(
            AiRateLimiter.ExceededException ex,
            jakarta.servlet.http.HttpServletResponse servletResponse) {
        ensureRequestId();
        AiRateLimiter.Quota q = ex.quota();
        servletResponse.setHeader(AiRateLimiter.HEADER_LIMIT, String.valueOf(q.limit()));
        servletResponse.setHeader(AiRateLimiter.HEADER_REMAINING, String.valueOf(q.remaining()));
        servletResponse.setHeader(AiRateLimiter.HEADER_RESET, String.valueOf(q.resetSeconds()));
        servletResponse.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(q.resetSeconds()));
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(ErrorResponse.of("RATE_LIMITED", ex.getMessage(), List.of()));
    }

    private static void ensureRequestId() {
        String id = MDC.get(RequestIdFilter.MDC_KEY);
        if (id == null || id.isBlank()) {
            MDC.put(RequestIdFilter.MDC_KEY, "req_" + UUID.randomUUID().toString().replace("-", ""));
        }
    }
}
