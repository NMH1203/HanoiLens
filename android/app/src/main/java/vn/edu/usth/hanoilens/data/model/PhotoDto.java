package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * OpenAPI {@code Photo} DTO parsed from {@code GET /v1/photos/{photoId}} responses (Task T25/T47).
 */
public class PhotoDto {

    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";

    @SerializedName("id")
    private String id;

    @SerializedName("visitId")
    private String visitId;

    @SerializedName("destinationId")
    private String destinationId;

    @SerializedName("status")
    private String status;

    @SerializedName("errorCode")
    private String errorCode;

    @SerializedName("caption")
    private String caption;

    @SerializedName("landmarkId")
    private String landmarkId;

    @SerializedName("capturedAt")
    private String capturedAt;

    @SerializedName("locationPrecision")
    private String locationPrecision;

    @SerializedName("variants")
    private List<PhotoVariantDto> variants;

    @SerializedName("thumbnailAssetUrl")
    private String thumbnailAssetUrl;

    @SerializedName("previewAssetUrl")
    private String previewAssetUrl;

    public PhotoDto() {
    }

    @Nullable
    public String getId() {
        return id;
    }

    @Nullable
    public String getVisitId() {
        return visitId;
    }

    @Nullable
    public String getDestinationId() {
        return destinationId;
    }

    @Nullable
    public String getStatus() {
        return status;
    }

    @Nullable
    public String getErrorCode() {
        return errorCode;
    }

    @Nullable
    public String getCaption() {
        return caption;
    }

    @Nullable
    public String getLandmarkId() {
        return landmarkId;
    }

    @Nullable
    public String getCapturedAt() {
        return capturedAt;
    }

    @Nullable
    public String getLocationPrecision() {
        return locationPrecision;
    }

    @NonNull
    public List<PhotoVariantDto> getVariants() {
        return variants == null ? Collections.emptyList() : variants;
    }

    @Nullable
    public String getThumbnailAssetUrl() {
        return thumbnailAssetUrl;
    }

    @Nullable
    public String getPreviewAssetUrl() {
        return previewAssetUrl;
    }

    /**
     * Resolves the short-lived signed thumbnail GET URL from {@code variants[kind=THUMBNAIL]},
     * falling back to {@code thumbnailAssetUrl} when present. Never returns raw {@code s3://} URIs.
     */
    @Nullable
    public String resolveThumbnailUrl() {
        for (PhotoVariantDto variant : getVariants()) {
            if (variant != null
                    && PhotoVariantDto.KIND_THUMBNAIL.equalsIgnoreCase(variant.getKind())
                    && isHttpUrl(variant.getUrl())) {
                return variant.getUrl();
            }
        }
        return isHttpUrl(thumbnailAssetUrl) ? thumbnailAssetUrl : null;
    }

    /**
     * Resolves the short-lived signed preview GET URL from {@code variants[kind=PREVIEW]},
     * falling back to {@code previewAssetUrl} or {@link #resolveThumbnailUrl()}.
     */
    @Nullable
    public String resolvePreviewUrl() {
        for (PhotoVariantDto variant : getVariants()) {
            if (variant != null
                    && PhotoVariantDto.KIND_PREVIEW.equalsIgnoreCase(variant.getKind())
                    && isHttpUrl(variant.getUrl())) {
                return variant.getUrl();
            }
        }
        if (isHttpUrl(previewAssetUrl)) {
            return previewAssetUrl;
        }
        return resolveThumbnailUrl();
    }

    /**
     * Returns the most recent {@code READY} {@code EDIT} variant with a valid HTTP(S) signed URL,
     * if the user has edited this photo (Task T56).
     */
    @Nullable
    public PhotoVariantDto resolveLatestReadyEditVariant() {
        PhotoVariantDto latest = null;
        for (PhotoVariantDto variant : getVariants()) {
            if (variant != null
                    && PhotoVariantDto.KIND_EDIT.equalsIgnoreCase(variant.getKind())
                    && STATUS_READY.equalsIgnoreCase(variant.getStatus())
                    && isHttpUrl(variant.getUrl())) {
                latest = variant;
            }
        }
        return latest;
    }

    /**
     * Resolves the best display URL for P34 Photo Viewer: prefers the latest {@code READY}
     * {@code EDIT} variant so saved edits appear immediately, then {@code PREVIEW}, then
     * {@code THUMBNAIL}. Never returns raw {@code s3://} URIs.
     */
    @Nullable
    public String resolveDisplayUrl() {
        PhotoVariantDto edit = resolveLatestReadyEditVariant();
        if (edit != null && isHttpUrl(edit.getUrl())) {
            return edit.getUrl();
        }
        return resolvePreviewUrl();
    }

    /**
     * Returns the {@code sourceVariantId} to send to {@code POST /v1/photos/{photoId}/exports}
     * (the latest {@code READY} {@code EDIT} variant when present, or {@code null} to export the
     * clean original photo).
     */
    @Nullable
    public String resolveSourceVariantIdForExport() {
        PhotoVariantDto edit = resolveLatestReadyEditVariant();
        return edit != null ? edit.getId() : null;
    }

    /** Finds a variant by its server ID (used while polling {@code EDIT} variant status). */
    @Nullable
    public PhotoVariantDto findVariantById(@Nullable String variantId) {
        if (variantId == null || variantId.trim().isEmpty()) {
            return null;
        }
        for (PhotoVariantDto variant : getVariants()) {
            if (variant != null && variantId.equals(variant.getId())) {
                return variant;
            }
        }
        return null;
    }

    private static boolean isHttpUrl(@Nullable String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        return trimmed.startsWith("https://") || trimmed.startsWith("http://");
    }

    @Nullable
    public static PhotoDto fromJson(@Nullable JsonObject obj) {
        if (obj == null) {
            return null;
        }
        PhotoDto dto = new PhotoDto();
        dto.id = stringOrNull(obj, "id");
        dto.visitId = stringOrNull(obj, "visitId");
        dto.destinationId = stringOrNull(obj, "destinationId");
        dto.status = stringOrNull(obj, "status");
        dto.errorCode = stringOrNull(obj, "errorCode");
        dto.caption = stringOrNull(obj, "caption");
        dto.landmarkId = stringOrNull(obj, "landmarkId");
        dto.capturedAt = stringOrNull(obj, "capturedAt");
        dto.locationPrecision = stringOrNull(obj, "locationPrecision");
        dto.thumbnailAssetUrl = stringOrNull(obj, "thumbnailAssetUrl");
        dto.previewAssetUrl = stringOrNull(obj, "previewAssetUrl");

        if (obj.has("variants") && obj.get("variants").isJsonArray()) {
            JsonArray arr = obj.getAsJsonArray("variants");
            List<PhotoVariantDto> list = new ArrayList<>(arr.size());
            for (JsonElement element : arr) {
                if (element != null && element.isJsonObject()) {
                    JsonObject vObj = element.getAsJsonObject();
                    list.add(new PhotoVariantDto(
                            stringOrNull(vObj, "id"),
                            stringOrNull(vObj, "kind"),
                            stringOrNull(vObj, "status"),
                            stringOrNull(vObj, "url")
                    ));
                }
            }
            dto.variants = list;
        }
        return dto;
    }

    @Nullable
    private static String stringOrNull(@NonNull JsonObject obj, @NonNull String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return null;
        }
        try {
            return obj.get(key).getAsString();
        } catch (Exception ignored) {
            return null;
        }
    }
}
