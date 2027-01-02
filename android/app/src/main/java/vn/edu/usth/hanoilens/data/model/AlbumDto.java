package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.List;

/** Matches backend {@code RecapDtos.AlbumView} (GET /v1/albums, GET /v1/albums/{id}). */
public class AlbumDto {

    public static final String KIND_JOURNEY = "JOURNEY";
    public static final String KIND_DESTINATION = "DESTINATION";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_FAILED = "FAILED";

    public static class DestinationNameOnly {
        @SerializedName("name") private String name;
        public String getName() { return name; }
    }

    public static class SectionPhoto {
        @SerializedName("photoId") private String photoId;
        @SerializedName("imageUrl") private String imageUrl;

        public String getPhotoId() { return photoId; }
        @Nullable public String getImageUrl() { return imageUrl; }
    }

    public static class Section {
        @SerializedName("destination") private DestinationNameOnly destination;
        @SerializedName("capturedAt") private String capturedAt;
        @SerializedName("photos") private List<SectionPhoto> photos;

        @Nullable public DestinationNameOnly getDestination() { return destination; }
        @Nullable public String getCapturedAt() { return capturedAt; }
        public List<SectionPhoto> getPhotos() { return photos == null ? new ArrayList<>() : photos; }
    }

    public static class PhotoSummary {
        @SerializedName("id") private String id;
        @SerializedName("status") private String status;
        @SerializedName("capturedAt") private String capturedAt;
        @SerializedName("thumbnailUrl") private String thumbnailUrl;

        public String getId() { return id; }
        public String getStatus() { return status; }
        @Nullable public String getCapturedAt() { return capturedAt; }
        @Nullable public String getThumbnailUrl() { return thumbnailUrl; }
    }

    @SerializedName("id") private String id;
    @SerializedName("kind") private String kind;
    @SerializedName("title") private String title;
    @SerializedName("status") private String status;
    @SerializedName("layout") private String layout;
    @SerializedName("locationPrecision") private String locationPrecision;
    @SerializedName("visitIds") private List<String> visitIds;
    @SerializedName("photos") private List<PhotoSummary> photos;
    @SerializedName("sections") private List<Section> sections;
    @SerializedName("createdAt") private String createdAt;

    public String getId() { return id; }
    public String getKind() { return kind; }
    public String getTitle() { return title; }
    public String getStatus() { return status; }
    @Nullable public String getLayout() { return layout; }
    @Nullable public String getLocationPrecision() { return locationPrecision; }
    public List<String> getVisitIds() { return visitIds == null ? new ArrayList<>() : visitIds; }
    public List<PhotoSummary> getPhotos() { return photos == null ? new ArrayList<>() : photos; }
    public List<Section> getSections() { return sections == null ? new ArrayList<>() : sections; }
    @Nullable public String getCreatedAt() { return createdAt; }

    public boolean isJourney() { return KIND_JOURNEY.equals(kind); }
    public boolean isReady() { return STATUS_READY.equals(status); }
    public boolean isProcessing() { return STATUS_PENDING.equals(status) || STATUS_PROCESSING.equals(status); }
    public boolean isFailed() { return STATUS_FAILED.equals(status); }

    @Nullable
    public String getCoverUrl() {
        for (PhotoSummary p : getPhotos()) {
            if (p.getThumbnailUrl() != null && !p.getThumbnailUrl().isEmpty()) {
                return p.getThumbnailUrl();
            }
        }
        for (Section s : getSections()) {
            for (SectionPhoto sp : s.getPhotos()) {
                if (sp.getImageUrl() != null && !sp.getImageUrl().isEmpty()) {
                    return sp.getImageUrl();
                }
            }
        }
        return null;
    }

    public int getPhotoCount() {
        if (!getPhotos().isEmpty()) {
            return getPhotos().size();
        }
        int total = 0;
        for (Section s : getSections()) {
            total += s.getPhotos().size();
        }
        return total;
    }
}
