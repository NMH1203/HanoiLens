package vn.edu.usth.hanoilens.modules.media.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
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

    // ---- Photo Editor Catalogue & Non-Destructive Edit Recipe DTOs (Task T48) ----

    public record StickerEntryDto(
            String id,
            String type,
            String imageUrl,
            boolean allowsText,
            UUID landmarkId,
            boolean available
    ) {
    }

    public record PresetEntryDto(
            String id,
            String name,
            String previewUrl
    ) {
    }

    public record EditPresetsResponse(
            List<PresetEntryDto> colorPresets,
            List<PresetEntryDto> captionFonts
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record CropDto(
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double x,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double y,
            @NotNull @DecimalMin(value = "0.0", inclusive = false) @DecimalMax("1.0") Double width,
            @NotNull @DecimalMin(value = "0.0", inclusive = false) @DecimalMax("1.0") Double height
    ) {
        @JsonAnySetter
        void rejectUnknown(String name, Object value) {
            throw new IllegalArgumentException("Unknown property: " + name);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record AdjustmentsDto(
            @DecimalMin("-1.0") @DecimalMax("1.0") Double exposure,
            @DecimalMin("-1.0") @DecimalMax("1.0") Double highlights,
            @DecimalMin("-1.0") @DecimalMax("1.0") Double shadows,
            @DecimalMin("-1.0") @DecimalMax("1.0") Double temperature
    ) {
        @JsonAnySetter
        void rejectUnknown(String name, Object value) {
            throw new IllegalArgumentException("Unknown property: " + name);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record StickerLayerDto(
            @NotBlank String stickerId,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double x,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double y,
            @DecimalMin("0.2") @DecimalMax("3.0") Double scale,
            @DecimalMin("-180.0") @DecimalMax("180.0") Double rotationDegrees,
            @Size(max = 40) String text
    ) {
        @JsonAnySetter
        void rejectUnknown(String name, Object value) {
            throw new IllegalArgumentException("Unknown property: " + name);
        }

        public double effectiveScale() {
            return scale == null ? 1.0 : scale;
        }

        public double effectiveRotationDegrees() {
            return rotationDegrees == null ? 0.0 : rotationDegrees;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record CaptionLayerDto(
            @NotBlank @Size(max = 80) String text,
            @NotBlank String fontId,
            @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "color must be a 6-digit hex code like #FFF8F1") String color,
            @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "backgroundColor must be a 6-digit hex code like #1F1B17") String backgroundColor,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double x,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double y,
            @DecimalMin("0.2") @DecimalMax("3.0") Double scale,
            @DecimalMin("-180.0") @DecimalMax("180.0") Double rotationDegrees
    ) {
        public CaptionLayerDto(
                String text,
                String fontId,
                String color,
                Double x,
                Double y,
                Double scale,
                Double rotationDegrees) {
            this(text, fontId, color, null, x, y, scale, rotationDegrees);
        }

        @JsonAnySetter
        void rejectUnknown(String name, Object value) {
            throw new IllegalArgumentException("Unknown property: " + name);
        }

        public String effectiveColor() {
            return (color == null || color.isBlank()) ? "#FFFFFF" : color;
        }

        public String effectiveBackgroundColor() {
            return (backgroundColor == null || backgroundColor.isBlank()) ? null : backgroundColor.trim();
        }

        public double effectiveScale() {
            return scale == null ? 1.0 : scale;
        }

        public double effectiveRotationDegrees() {
            return rotationDegrees == null ? 0.0 : rotationDegrees;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record PhotoEditRequest(
            @Valid CropDto crop,
            @DecimalMin("-180.0") @DecimalMax("180.0") Double rotationDegrees,
            @Valid AdjustmentsDto adjustments,
            @Size(max = 64) String colorPreset,
            @Size(max = 20) List<@NotNull @Valid StickerLayerDto> stickers,
            @Size(max = 5) List<@NotNull @Valid CaptionLayerDto> captions
    ) {
        @JsonAnySetter
        void rejectUnknown(String name, Object value) {
            throw new IllegalArgumentException("Unknown property: " + name);
        }
    }

    // ---- Watermarked Photo Export DTOs (Task T40) ----

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record PhotoExportRequest(
            UUID sourceVariantId,
            @NotBlank @Size(max = 32) String style,
            @Size(max = 10) List<@NotBlank String> fields,
            @NotNull LocationPrecision locationPrecision,
            @NotBlank @Pattern(regexp = "JPEG", message = "format must be JPEG") String format,
            @Min(1) @Max(100) Integer quality
    ) {
        @JsonAnySetter
        void rejectUnknown(String name, Object value) {
            throw new IllegalArgumentException("Unknown property: " + name);
        }

        public int effectiveQuality() {
            return quality == null ? 90 : quality;
        }

        public List<String> effectiveFields() {
            return fields == null ? List.of() : fields;
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ExportResponse(
            UUID id,
            String status,
            String statusUrl,
            String downloadUrl,
            Instant expiresAt
    ) {
    }
}
