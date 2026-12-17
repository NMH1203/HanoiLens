package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Body of {@code POST /ai/qa}. {@code landmarkId} is optional and must be a landmark the user unlocked. */
public class QaRequest {

    @SerializedName("destinationId")
    private final String destinationId;

    @SerializedName("landmarkId")
    private final String landmarkId;

    @SerializedName("question")
    private final String question;

    @SerializedName("locale")
    private final String locale;

    public QaRequest(String destinationId, String landmarkId, String question, String locale) {
        this.destinationId = destinationId;
        this.landmarkId = landmarkId;
        this.question = question;
        this.locale = locale;
    }
}
