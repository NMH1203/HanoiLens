package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;

/**
 * Request body for {@code POST /v1/ai/qa} ({@code components.schemas.QaRequest}).
 * Carries only destination/landmark identifiers, question text, and locale — never GPS coordinates.
 */
public class QaRequestDto {

    @SerializedName("destinationId")
    private final String destinationId;

    @SerializedName("landmarkId")
    private final String landmarkId;

    @SerializedName("question")
    private final String question;

    @SerializedName("locale")
    private final String locale;

    public QaRequestDto(
            String destinationId,
            @Nullable String landmarkId,
            String question,
            @Nullable String locale) {
        this.destinationId = destinationId;
        this.landmarkId = (landmarkId == null || landmarkId.trim().isEmpty()) ? null : landmarkId;
        this.question = question;
        this.locale = locale;
    }

    public String getDestinationId() {
        return destinationId;
    }

    @Nullable
    public String getLandmarkId() {
        return landmarkId;
    }

    public String getQuestion() {
        return question;
    }

    @Nullable
    public String getLocale() {
        return locale;
    }
}
