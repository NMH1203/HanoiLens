package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Request body for {@code PUT /v1/visits/{visitId}/landmarks/{landmarkId}}. */
public class UnlockLandmarkRequestDto {

    @SerializedName("recognitionId")
    private final String recognitionId;

    public UnlockLandmarkRequestDto(String recognitionId) {
        this.recognitionId = recognitionId;
    }

    public String getRecognitionId() {
        return recognitionId;
    }
}
