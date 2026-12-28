package vn.edu.usth.hanoilens.modules.media.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;

/**
 * Request and response DTOs for {@code POST /v1/ai/recognize-landmark} and
 * {@code POST /v1/ai/recognize-and-unlock-heritage}.
 */
public final class RecognitionDtos {

    private RecognitionDtos() {
    }

    public record RecognizeLandmarkRequest(
            @NotBlank(message = "photoId is required.") String photoId) {
    }

    public record RecognitionView(
            String id,
            String landmarkId,
            double confidence,
            String result) {
    }

    /**
     * Standalone camera recognition request when unlocking a heritage site directly from Home.
     * Raw coordinates are optional, evaluated in-memory only, and never persisted or sent to AI runtime.
     */
    public record RecognizeAndUnlockHeritageRequest(
            @NotBlank(message = "imageBase64 is required.") String imageBase64,
            @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
            @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
            String locationPrecision) {
    }

    public record RecognitionUnlockView(
            String id,
            String result,
            double confidence,
            String destinationId,
            String destinationName,
            String landmarkId,
            String landmarkName,
            String visitId,
            boolean gpsConfirmed,
            boolean newStamp,
            String stampArtworkUrl) {
    }
}
