package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Response of POST /visits/{id}/end. {@code recap} is null when the profile has autoJourneyAlbum off. */
public class EndVisitResponseDto {
    public static class Ended {
        @SerializedName("id") private String id;
        @SerializedName("status") private String status;
        @SerializedName("endedAt") private String endedAt;

        public String getId() { return id; }
        public String getStatus() { return status; }
        public String getEndedAt() { return endedAt; }
    }

    public static class RecapRef {
        @SerializedName("id") private String id;
        @SerializedName("status") private String status;

        public String getId() { return id; }
        public String getStatus() { return status; }
    }

    @SerializedName("visit") private Ended visit;
    @SerializedName("recap") private RecapRef recap;

    public Ended getVisit() { return visit; }
    public RecapRef getRecap() { return recap; }
}
