package vn.edu.usth.hanoilens.modules.media.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Request and response DTOs for {@code POST /v1/ai/recognize-landmark} ({@code openapi.yaml} §AI).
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
}
