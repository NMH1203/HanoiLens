package vn.edu.usth.hanoilens.modules.ai.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/** Request/response bodies of {@code POST /v1/ai/qa} (openapi QaRequest / QaAnswer). */
public final class AiDtos {

    private AiDtos() {
    }

    /** {@code landmarkId} is an optional focus and must be a landmark the caller has unlocked. */
    public record QaRequest(
            @NotBlank String destinationId,
            String landmarkId,
            @NotBlank @Size(max = 1000) String question,
            @Size(max = 35) String locale) {
    }

    public record QaSource(String title, String url) {
    }

    public record QaAnswer(
            String answer,
            List<QaSource> sources,
            @JsonProperty("isAiGenerated") boolean isAiGenerated,
            Instant generatedAt) {
    }
}
