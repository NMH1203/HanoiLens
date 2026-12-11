package vn.edu.usth.hanoilens.modules.media.controller;

import java.util.List;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.edu.usth.hanoilens.modules.media.service.ImageValidationException;
import vn.edu.usth.hanoilens.shared.ErrorResponse;

/**
 * Maps {@link ImageValidationException} inside the media module to deterministic client error
 * responses so validation failures never fall through to {@code 500 INTERNAL_ERROR}.
 */
@RestControllerAdvice(basePackages = "vn.edu.usth.hanoilens.modules.media")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class MediaExceptionHandler {

    @ExceptionHandler(ImageValidationException.class)
    public ResponseEntity<ErrorResponse> handleImageValidation(ImageValidationException ex) {
        String code = ex.getErrorCode() != null && !ex.getErrorCode().isBlank()
                ? ex.getErrorCode()
                : ImageValidationException.CODE_INVALID_IMAGE;

        return switch (code) {
            case ImageValidationException.CODE_TOO_LARGE -> ResponseEntity
                    .status(HttpStatus.PAYLOAD_TOO_LARGE)
                    .body(ErrorResponse.of(code, "Image exceeds the maximum allowed file size.", List.of()));
            case ImageValidationException.CODE_UNSUPPORTED_MEDIA_TYPE -> ResponseEntity
                    .status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                    .body(ErrorResponse.of(code,
                            "Only valid JPEG and PNG images matching the declared media type are supported.",
                            List.of()));
            case ImageValidationException.CODE_IMAGE_DIMENSIONS_EXCEEDED -> ResponseEntity
                    .status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .body(ErrorResponse.of(code, "Image dimensions or pixel count exceed allowed limits.", List.of()));
            case ImageValidationException.CODE_INVALID_IMAGE -> ResponseEntity
                    .status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .body(ErrorResponse.of(code, "Uploaded image is malformed, truncated, or cannot be decoded.", List.of()));
            default -> ResponseEntity
                    .status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .body(ErrorResponse.of(code, "Uploaded image failed validation.", List.of()));
        };
    }
}
