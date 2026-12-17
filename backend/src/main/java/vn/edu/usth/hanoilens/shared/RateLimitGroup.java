package vn.edu.usth.hanoilens.shared;

/**
 * Rate-limit groups defined by {@code docs/API.md} §14 and {@code x-rate-limit-group} in {@code openapi.yaml}.
 */
public enum RateLimitGroup {
    PUBLIC_DISCOVERY,
    LOCATION,
    MEDIA,
    AI_INFERENCE,
    AUTHENTICATION,
    ADMINISTRATION;

    /** Maps an incoming {@code /v1/...} path to its configured rate-limit group. */
    public static RateLimitGroup resolve(String path) {
        if (path == null) {
            return PUBLIC_DISCOVERY;
        }
        if (path.startsWith("/v1/admin/") || path.equals("/v1/admin")) {
            return ADMINISTRATION;
        }
        if (path.startsWith("/v1/auth/") || path.equals("/v1/auth")) {
            return AUTHENTICATION;
        }
        if (path.startsWith("/v1/ai/") || path.equals("/v1/ai")) {
            return AI_INFERENCE;
        }
        if (path.equals("/v1/destinations/nearby")
                || path.equals("/v1/events/nearby")
                || (path.startsWith("/v1/destinations/") && path.endsWith("/arrival-checks"))) {
            return LOCATION;
        }
        if (path.startsWith("/v1/media/") || path.equals("/v1/media")
                || path.startsWith("/v1/photos/") || path.equals("/v1/photos")
                || path.startsWith("/v1/exports/") || path.equals("/v1/exports")
                || path.startsWith("/v1/albums/") || path.equals("/v1/albums")
                || path.startsWith("/v1/recaps/") || path.equals("/v1/recaps")
                || path.equals("/v1/stickers") || path.equals("/v1/edit-presets")) {
            return MEDIA;
        }
        return PUBLIC_DISCOVERY;
    }
}
