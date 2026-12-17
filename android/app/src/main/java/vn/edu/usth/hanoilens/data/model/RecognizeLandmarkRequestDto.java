package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Request body for {@code POST /v1/ai/recognize-landmark}. Never carries device coordinates. */
public class RecognizeLandmarkRequestDto {

    @SerializedName("photoId")
    private final String photoId;

    public RecognizeLandmarkRequestDto(String photoId) {
        this.photoId = photoId;
    }

    public String getPhotoId() {
        return photoId;
    }
}
