package vn.edu.usth.hanoilens.modules.media.service;

/**
 * Exception raised when an uploaded image fails security or integrity validation.
 * Carries a short machine-readable {@code errorCode} suitable for {@code photos.processing_error_code}
 * (V6__processing_status_and_event_ingestion.sql) without leaking raw exception text.
 */
public class ImageValidationException extends RuntimeException {

    public static final String CODE_TOO_LARGE = "TOO_LARGE";
    public static final String CODE_UNSUPPORTED_MEDIA_TYPE = "UNSUPPORTED_MEDIA_TYPE";
    public static final String CODE_IMAGE_DIMENSIONS_EXCEEDED = "IMAGE_DIMENSIONS_EXCEEDED";
    public static final String CODE_INVALID_IMAGE = "INVALID_IMAGE";

    private final String errorCode;

    public ImageValidationException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ImageValidationException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public static ImageValidationException tooLarge(String message) {
        return new ImageValidationException(CODE_TOO_LARGE, message);
    }

    public static ImageValidationException unsupportedMediaType(String message) {
        return new ImageValidationException(CODE_UNSUPPORTED_MEDIA_TYPE, message);
    }

    public static ImageValidationException dimensionsExceeded(String message) {
        return new ImageValidationException(CODE_IMAGE_DIMENSIONS_EXCEEDED, message);
    }

    public static ImageValidationException invalidImage(String message) {
        return new ImageValidationException(CODE_INVALID_IMAGE, message);
    }

    public static ImageValidationException invalidImage(String message, Throwable cause) {
        return new ImageValidationException(CODE_INVALID_IMAGE, message, cause);
    }
}
