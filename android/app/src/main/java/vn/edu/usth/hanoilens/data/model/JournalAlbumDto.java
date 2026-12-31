package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;

/** openapi Album (summary fields). kind is DESTINATION (automatic) or JOURNEY (made by the user). */
public class JournalAlbumDto {
    @SerializedName("id") private String id;
    @SerializedName("kind") private String kind;
    @SerializedName("title") private String title;
    @SerializedName("status") private String status;
    @SerializedName("createdAt") private String createdAt;

    public String getId() { return id; }
    public String getKind() { return kind; }
    @Nullable public String getTitle() { return title; }
    /** ProcessingStatus: PENDING | PROCESSING | READY | FAILED. */
    public String getStatus() { return status; }
    public String getCreatedAt() { return createdAt; }
    public boolean isAutomatic() { return "DESTINATION".equals(kind); }
}
