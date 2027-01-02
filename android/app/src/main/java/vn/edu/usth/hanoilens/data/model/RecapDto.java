package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.List;

/** Matches backend {@code RecapDtos.RecapView} (GET /v1/recaps, GET /v1/recaps/{id}). */
public class RecapDto {

    public static class DestinationBrief {
        @SerializedName("id") private String id;
        @SerializedName("name") private String name;

        public String getId() { return id; }
        public String getName() { return name; }
    }

    public static class RecapPhoto {
        @SerializedName("photoId") private String photoId;
        @SerializedName("position") private int position;
        @SerializedName("imageUrl") private String imageUrl;

        public String getPhotoId() { return photoId; }
        public int getPosition() { return position; }
        @Nullable public String getImageUrl() { return imageUrl; }
    }

    @SerializedName("id") private String id;
    @SerializedName("type") private String type;
    @SerializedName("status") private String status;
    @SerializedName("title") private String title;
    @SerializedName("note") private String note;
    @SerializedName("destination") private DestinationBrief destination;
    @SerializedName("summary") private String summary;
    @SerializedName("photoCount") private int photoCount;
    @SerializedName("photos") private List<RecapPhoto> photos;
    @SerializedName("createdAt") private String createdAt;

    public String getId() { return id; }
    public String getType() { return type; }
    public String getStatus() { return status; }
    @Nullable public String getTitle() { return title; }
    @Nullable public String getNote() { return note; }
    @Nullable public DestinationBrief getDestination() { return destination; }
    @Nullable public String getSummary() { return summary; }
    public int getPhotoCount() { return photoCount; }
    public List<RecapPhoto> getPhotos() { return photos == null ? new ArrayList<>() : photos; }
    @Nullable public String getCreatedAt() { return createdAt; }

    @Nullable
    public String getCoverUrl() {
        for (RecapPhoto p : getPhotos()) {
            if (p.getImageUrl() != null && !p.getImageUrl().isEmpty()) {
                return p.getImageUrl();
            }
        }
        return null;
    }
}
