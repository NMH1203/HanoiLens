package vn.edu.usth.hanoilens.modules.destination.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/**
 * Request and response DTOs for {@code POST /v1/ai/qa} ({@code openapi.yaml} §AI).
 */
public final class QaDtos {

    private QaDtos() {
    }

    public record QaRequest(
            @NotBlank(message = "destinationId is required.") String destinationId,
            String landmarkId,
            @NotBlank(message = "question is required.")
            @Size(min = 1, max = 1000, message = "question must be 1 to 1000 characters.") String question,
            String locale) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record QaSourceView(String title, String url) {
    }

    public record QaAnswerView(
            String answer,
            List<QaSourceView> sources,
            boolean isAiGenerated,
            Instant generatedAt) {
    }
}
