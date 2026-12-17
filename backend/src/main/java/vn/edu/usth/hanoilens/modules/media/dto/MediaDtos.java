package vn.edu.usth.hanoilens.modules.media.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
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
            @NotNull @Min(1) Long sizeBytes,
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

    public record GeoPointDto(
            double latitude,
            double longitude
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PhotoVariantResponse(
            UUID id,
            String kind,
            String status,
            String url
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
            GeoPointDto location,
            List<String> techniqueTags,
            List<PhotoVariantResponse> variants,
            Instant processedAt,
            String thumbnailAssetUrl,
            String previewAssetUrl
    ) {
        public UUID photoId() {
            return id;
        }
    }

    /**
     * Partial update payload for {@code PATCH /v1/photos/{photoId}}. Tracks field presence explicitly
     * so clients can clear {@code landmarkId} by passing {@code {"landmarkId": null}} while rejecting
     * empty {@code {}} payloads ({@code minProperties: 1} in {@code openapi.yaml}).
     */
    public static final class UpdatePhotoRequest {

        @Size(max = 280)
        private String caption;
        private boolean captionProvided;

        private UUID landmarkId;
        private boolean landmarkIdProvided;

        private LocationPrecision locationPrecision;
        private boolean locationPrecisionProvided;

        @Size(max = 20)
        private List<@NotBlank @Size(max = 64) String> techniqueTags;
        private boolean techniqueTagsProvided;

        public UpdatePhotoRequest() {
        }

        public String getCaption() {
            return caption;
        }

        @JsonSetter("caption")
        public void setCaption(String caption) {
            this.caption = caption;
            this.captionProvided = true;
        }

        public boolean isCaptionProvided() {
            return captionProvided;
        }

        public UUID getLandmarkId() {
            return landmarkId;
        }

        @JsonSetter("landmarkId")
        public void setLandmarkId(UUID landmarkId) {
            this.landmarkId = landmarkId;
            this.landmarkIdProvided = true;
        }

        public boolean isLandmarkIdProvided() {
            return landmarkIdProvided;
        }

        public LocationPrecision getLocationPrecision() {
            return locationPrecision;
        }

        @JsonSetter("locationPrecision")
        public void setLocationPrecision(LocationPrecision locationPrecision) {
            this.locationPrecision = locationPrecision;
            this.locationPrecisionProvided = true;
        }

        public boolean isLocationPrecisionProvided() {
            return locationPrecisionProvided;
        }

        public List<String> getTechniqueTags() {
            return techniqueTags;
        }

        @JsonSetter("techniqueTags")
        public void setTechniqueTags(List<String> techniqueTags) {
            this.techniqueTags = techniqueTags;
            this.techniqueTagsProvided = true;
        }

        public boolean isTechniqueTagsProvided() {
            return techniqueTagsProvided;
        }

        public boolean hasAnyField() {
            return captionProvided || landmarkIdProvided || locationPrecisionProvided || techniqueTagsProvided;
        }
    }
}
