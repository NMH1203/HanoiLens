package vn.edu.usth.hanoilens.shared;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Per-group rate-limit quotas and window duration ({@code docs/API.md} §14).
 * Defaults preserve the relative policy: Public Discovery (high) > Media / Location / Admin > Auth / AI (low).
 */
@ConfigurationProperties(prefix = "hanoilens.rate-limit")
public record RateLimitProperties(
        Boolean enabled,
        Duration window,
        Integer publicDiscoveryMax,
        Integer locationMax,
        Integer mediaMax,
        Integer aiInferenceMax,
        Integer authenticationMax,
        Integer administrationMax) {

    public RateLimitProperties {
        if (enabled == null) {
            enabled = true;
        }
        if (window == null || window.isZero() || window.isNegative()) {
            window = Duration.ofMinutes(1);
        }
        if (publicDiscoveryMax == null || publicDiscoveryMax < 1) {
            publicDiscoveryMax = 600;
        }
        if (locationMax == null || locationMax < 1) {
            locationMax = 300;
        }
        if (mediaMax == null || mediaMax < 1) {
            mediaMax = 500;
        }
        if (aiInferenceMax == null || aiInferenceMax < 1) {
            aiInferenceMax = 60;
        }
        if (authenticationMax == null || authenticationMax < 1) {
            authenticationMax = 200;
        }
        if (administrationMax == null || administrationMax < 1) {
            administrationMax = 300;
        }
    }

    public static RateLimitProperties defaults() {
        return new RateLimitProperties(true, Duration.ofMinutes(1), 600, 300, 500, 60, 200, 300);
    }

    public int limitFor(RateLimitGroup group) {
        return switch (group) {
            case PUBLIC_DISCOVERY -> publicDiscoveryMax;
            case LOCATION -> locationMax;
            case MEDIA -> mediaMax;
            case AI_INFERENCE -> aiInferenceMax;
            case AUTHENTICATION -> authenticationMax;
            case ADMINISTRATION -> administrationMax;
        };
    }
}
