package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;
import java.util.List;

/** {@code data} of the {@code POST /ai/qa} response: the answer plus the sources it was built from. */
public class QaAnswerDto {

    public static class Source {
        @SerializedName("title")
        private String title;

        @SerializedName("url")
        private String url;

        public String getTitle() { return title; }

        public String getUrl() { return url; }
    }

    @SerializedName("answer")
    private String answer;

    @SerializedName("sources")
    private List<Source> sources;

    @SerializedName("isAiGenerated")
    private boolean aiGenerated;

    @SerializedName("generatedAt")
    private String generatedAt;

    public String getAnswer() { return answer; }

    public List<Source> getSources() { return sources; }

    public boolean isAiGenerated() { return aiGenerated; }

    public String getGeneratedAt() { return generatedAt; }
}
