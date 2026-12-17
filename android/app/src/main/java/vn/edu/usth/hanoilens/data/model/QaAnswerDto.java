package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;
import java.util.Collections;
import java.util.List;

/** Response payload of {@code POST /v1/ai/qa} ({@code components.schemas.QaAnswer}). */
public class QaAnswerDto {

    @SerializedName("answer")
    private String answer;

    @SerializedName("sources")
    private List<QaSourceDto> sources;

    @SerializedName("isAiGenerated")
    private boolean isAiGenerated;

    @SerializedName("generatedAt")
    private String generatedAt;

    public String getAnswer() {
        return answer == null ? "" : answer;
    }

    public List<QaSourceDto> getSources() {
        return sources == null ? Collections.emptyList() : sources;
    }

    public boolean isAiGenerated() {
        return isAiGenerated;
    }

    @Nullable
    public String getGeneratedAt() {
        return generatedAt;
    }

    public static class QaSourceDto {
        @SerializedName("title")
        private String title;

        @SerializedName("url")
        private String url;

        public QaSourceDto() {
        }

        public QaSourceDto(String title, @Nullable String url) {
            this.title = title;
            this.url = url;
        }

        public String getTitle() {
            return title == null ? "" : title;
        }

        @Nullable
        public String getUrl() {
            return url;
        }
    }
}
