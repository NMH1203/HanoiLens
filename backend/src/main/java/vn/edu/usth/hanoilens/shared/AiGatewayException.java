package vn.edu.usth.hanoilens.shared;

/**
 * Raised when the internal AI inference runtime is unreachable, times out, or returns an invalid payload.
 * Mapped to {@code 503 SERVICE_UNAVAILABLE} with {@code Retry-After} without leaking upstream details.
 */
public class AiGatewayException extends RuntimeException {

    private final int retryAfterSeconds;

    public AiGatewayException(String safeMessage, int retryAfterSeconds) {
        super(safeMessage);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public AiGatewayException(String safeMessage, int retryAfterSeconds, Throwable cause) {
        super(safeMessage, cause);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public int retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
