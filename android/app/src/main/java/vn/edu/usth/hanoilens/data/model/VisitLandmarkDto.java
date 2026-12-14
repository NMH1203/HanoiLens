package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

public class VisitLandmarkDto {
    @SerializedName("landmarkId") private String landmarkId;
    @SerializedName("recognitionId") private String recognitionId;
    @SerializedName("unlockedAt") private String unlockedAt;

    public String getLandmarkId() { return landmarkId; }
    public String getRecognitionId() { return recognitionId; }
    public String getUnlockedAt() { return unlockedAt; }
}
