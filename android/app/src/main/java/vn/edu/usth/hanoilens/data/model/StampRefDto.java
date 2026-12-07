package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** {@code StampRef} of openapi.yaml: the stamp collected by a visit. */
public class StampRefDto {

    @SerializedName("id")
    private String id;

    @SerializedName("kind")
    private String kind;

    @SerializedName("artworkUrl")
    private String artworkUrl;

    public String getId() {
        return id;
    }

    public String getKind() {
        return kind;
    }

    public String getArtworkUrl() {
        return artworkUrl;
    }
}
