package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;

/** Response payload of {@code POST /v1/ai/recognize-landmark} ({@code components.schemas.Recognition}). */
public class RecognitionResultDto {

    public static final String RESULT_RECOGNIZED = "RECOGNIZED";
    public static final String RESULT_UNKNOWN = "UNKNOWN";

    @SerializedName("id")
    private String id;

    @SerializedName("landmarkId")
    private String landmarkId;

    @SerializedName("confidence")
    private double confidence;

    @SerializedName("result")
    private String result;

    public String getId() {
        return id;
    }

    @Nullable
    public String getLandmarkId() {
        return landmarkId;
    }

    public double getConfidence() {
        return confidence;
    }

    public String getResult() {
        return result;
    }

    public boolean isRecognized() {
        return RESULT_RECOGNIZED.equals(result) && landmarkId != null && !landmarkId.isEmpty();
    }
}
