package vn.edu.usth.hanoilens.modules.media.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import vn.edu.usth.hanoilens.shared.LocationPrecision;

public final class MediaDtos {

    private MediaDtos() {
    }

    public record CreateUploadRequest(
            @NotNull UUID visitId,
            @NotBlank @Size(max = 255) String fileName,
            @NotBlank @Pattern(regexp = "image/(jpeg|png)", message = "contentType must be image/jpeg or image/png") String contentType,
            @NotNull @Min(1) @Max(26214400) Long sizeBytes,
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9+/]{43}=$", message = "sha256 must be a Base64-encoded SHA-256 digest") String sha256,
            Instant capturedAt,
            LocationPrecision locationPrecision
    ) {
    }

    public record UploadSessionResponse(
            UUID uploadId,
            String uploadUrl,
            String method,
            Map<String, String> requiredHeaders,
            Instant expiresAt
    ) {
    }

    public record CompleteUploadRequest(
            String etag
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PhotoResponse(
            UUID id,
            UUID visitId,
            UUID destinationId,
            UUID landmarkId,
            String status,
            String errorCode,
            String caption,
            Instant capturedAt,
            LocationPrecision locationPrecision,
            Instant processedAt,
            String thumbnailAssetUrl,
            String previewAssetUrl
    ) {
        public UUID photoId() {
            return id;
        }
    }
}
