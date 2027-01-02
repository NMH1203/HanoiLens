package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Matches backend {@code RecapDtos.AlbumCreatedView} (202 from POST /v1/albums). */
public class AlbumCreatedDto {
    @SerializedName("id") private String id;
    @SerializedName("kind") private String kind;
    @SerializedName("status") private String status;
    @SerializedName("statusUrl") private String statusUrl;

    public String getId() { return id; }
    public String getKind() { return kind; }
    public String getStatus() { return status; }
    public String getStatusUrl() { return statusUrl; }
}
