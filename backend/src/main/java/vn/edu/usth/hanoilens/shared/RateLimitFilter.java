package vn.edu.usth.hanoilens.shared;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Attaches {@code RateLimit-Limit}, {@code RateLimit-Remaining}, and {@code RateLimit-Reset} headers to
 * {@code /v1/**} responses and enforces per-group sliding-window quotas ({@code docs/API.md} §14).
 * Ordered at {@code 0} so it runs after {@link RequestIdFilter} and Spring Security ({@code -100}).
 */
@Component
@Order(0)
public class RateLimitFilter extends OncePerRequestFilter {

    public static final String HEADER_LIMIT = "RateLimit-Limit";
    public static final String HEADER_REMAINING = "RateLimit-Remaining";
    public static final String HEADER_RESET = "RateLimit-Reset";

    private final RateLimitService rateLimits;
    private final ObjectMapper mapper;

    public RateLimitFilter(RateLimitService rateLimits, ObjectMapper mapper) {
        this.rateLimits = rateLimits;
        this.mapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri == null || !uri.startsWith("/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        RateLimitGroup group = RateLimitGroup.resolve(request.getRequestURI());
        String subject = resolveSubject(request);
        RateLimitService.Decision decision = rateLimits.tryAcquire(group, subject);

        response.setHeader(HEADER_LIMIT, String.valueOf(decision.limit()));
        response.setHeader(HEADER_REMAINING, String.valueOf(decision.remaining()));
        response.setHeader(HEADER_RESET, String.valueOf(decision.resetSeconds()));

        if (!decision.allowed()) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(decision.resetSeconds()));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            mapper.writeValue(response.getOutputStream(),
                    ErrorResponse.of("RATE_LIMITED", "Rate limit exceeded. Try again later.", List.of()));
            return;
        }

        chain.doFilter(request, response);
    }

    private static String resolveSubject(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)
                && auth.getName() != null && !auth.getName().isBlank()) {
            return "user:" + auth.getName();
        }
        String ip = request.getRemoteAddr();
        return "ip:" + (ip == null || ip.isBlank() ? "unknown" : ip);
    }
}
