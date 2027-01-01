package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.List;

/** openapi Photo, as listed in a visit. URLs are short-lived signed URLs with EXIF already stripped. */
public class JournalPhotoDto {

    public static class Variant {
        @SerializedName("kind") private String kind;
        @SerializedName("status") private String status;
        @SerializedName("url") private String url;

        public String getKind() { return kind; }
        public String getStatus() { return status; }
        @Nullable public String getUrl() { return url; }
    }

    @SerializedName("id") private String id;
    @SerializedName("visitId") private String visitId;
    @SerializedName("status") private String status;
    @SerializedName("capturedAt") private String capturedAt;
    @SerializedName("variants") private List<Variant> variants;

    public String getId() { return id; }
    public String getVisitId() { return visitId; }
    public String getStatus() { return status; }
    public String getCapturedAt() { return capturedAt; }

    public List<Variant> getVariants() {
        return variants == null ? new ArrayList<>() : variants;
    }

    /**
     * The image to show in a grid: prefers the latest {@code READY} {@code EDIT} variant so edited
     * photos reflect saved changes immediately, then falls back to {@code THUMBNAIL}, then
     * {@code PREVIEW}, or {@code null} while still processing.
     */
    @Nullable
    public String thumbnailUrl() {
        String latestReadyEdit = null;
        String thumb = null;
        String preview = null;
        for (Variant v : getVariants()) {
            if (v == null || v.getUrl() == null || v.getUrl().trim().isEmpty()) {
                continue;
            }
            String kind = v.getKind();
            if ("EDIT".equalsIgnoreCase(kind) && "READY".equalsIgnoreCase(v.getStatus())) {
                latestReadyEdit = v.getUrl();
            } else if ("THUMBNAIL".equalsIgnoreCase(kind) && thumb == null) {
                thumb = v.getUrl();
            } else if ("PREVIEW".equalsIgnoreCase(kind) && preview == null) {
                preview = v.getUrl();
            }
        }
        if (latestReadyEdit != null) {
            return latestReadyEdit;
        }
        return thumb != null ? thumb : preview;
    }
}
