package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;

/** Response payload of {@code POST /v1/ai/recognize-and-unlock-heritage}. */
public class RecognitionUnlockResultDto {

    @SerializedName("id")
    private String id;

    @SerializedName("result")
    private String result;

    @SerializedName("confidence")
    private double confidence;

    @SerializedName("destinationId")
    @Nullable
    private String destinationId;

    @SerializedName("destinationName")
    @Nullable
    private String destinationName;

    @SerializedName("landmarkId")
    @Nullable
    private String landmarkId;

    @SerializedName("landmarkName")
    @Nullable
    private String landmarkName;

    @SerializedName("visitId")
    @Nullable
    private String visitId;

    @SerializedName("gpsConfirmed")
    private boolean gpsConfirmed;

    @SerializedName("newStamp")
    private boolean newStamp;

    @SerializedName("stampArtworkUrl")
    @Nullable
    private String stampArtworkUrl;

    @Nullable public String getId() { return id; }
    @Nullable public String getResult() { return result; }
    public double getConfidence() { return confidence; }
    @Nullable public String getDestinationId() { return destinationId; }
    @Nullable public String getDestinationName() { return destinationName; }
    @Nullable public String getLandmarkId() { return landmarkId; }
    @Nullable public String getLandmarkName() { return landmarkName; }
    @Nullable public String getVisitId() { return visitId; }
    public boolean isGpsConfirmed() { return gpsConfirmed; }
    public boolean isNewStamp() { return newStamp; }
    @Nullable public String getStampArtworkUrl() { return stampArtworkUrl; }

    public boolean isRecognized() {
        return "RECOGNIZED".equalsIgnoreCase(result)
                && visitId != null && !visitId.trim().isEmpty()
                && destinationId != null && !destinationId.trim().isEmpty();
    }
}
