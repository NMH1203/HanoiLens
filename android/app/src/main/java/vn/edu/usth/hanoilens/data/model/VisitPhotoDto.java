package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;
import java.util.Collections;
import java.util.List;

/** Photo item returned by {@code GET /v1/visits/{visitId}/photos}. */
public class VisitPhotoDto {
    @SerializedName("id") private String id;
    @SerializedName("visitId") private String visitId;
    @SerializedName("status") private String status;
    @SerializedName("capturedAt") private String capturedAt;
    @SerializedName("thumbnailUrl") private String thumbnailUrl;
    @SerializedName("thumbnailAssetUrl") private String thumbnailAssetUrl;
    @SerializedName("previewAssetUrl") private String previewAssetUrl;
    @SerializedName("imageUrl") private String imageUrl;
    @SerializedName("originalUrl") private String originalUrl;
    @SerializedName("variants") private List<PhotoVariantDto> variants;

    public String getId() { return id; }
    @Nullable public String getVisitId() { return visitId; }
    @Nullable public String getStatus() { return status; }
    @Nullable public String getCapturedAt() { return capturedAt; }
    public List<PhotoVariantDto> getVariants() { return variants == null ? Collections.emptyList() : variants; }

    /** Only show photos that succeeded processing and have a renderable HTTP thumbnail/preview URL. */
    public boolean isReadyForDisplay() {
        return !"FAILED".equalsIgnoreCase(status) && getDisplayUrl() != null;
    }

    @Nullable
    public String getDisplayUrl() {
        for (PhotoVariantDto v : getVariants()) {
            if (v != null && PhotoVariantDto.KIND_THUMBNAIL.equalsIgnoreCase(v.getKind()) && isHttp(v.getUrl())) {
                return v.getUrl();
            }
        }
        for (PhotoVariantDto v : getVariants()) {
            if (v != null && PhotoVariantDto.KIND_PREVIEW.equalsIgnoreCase(v.getKind()) && isHttp(v.getUrl())) {
                return v.getUrl();
            }
        }
        if (isHttp(thumbnailUrl)) return thumbnailUrl;
        if (isHttp(thumbnailAssetUrl)) return thumbnailAssetUrl;
        if (isHttp(previewAssetUrl)) return previewAssetUrl;
        if (isHttp(imageUrl)) return imageUrl;
        if (isHttp(originalUrl)) return originalUrl;
        return null;
    }

    private static boolean isHttp(@Nullable String url) {
        if (url == null) return false;
        String t = url.trim();
        return t.startsWith("http://") || t.startsWith("https://");
    }
}
