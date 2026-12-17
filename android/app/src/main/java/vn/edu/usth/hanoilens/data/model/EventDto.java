package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.Nullable;
import com.google.gson.annotations.SerializedName;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/** openapi.yaml schema Event. {@code status} is the time phase: SCHEDULED | ONGOING | ENDED. */
public class EventDto {
    public static final String SCHEDULED = "SCHEDULED";
    public static final String ONGOING = "ONGOING";
    public static final String ENDED = "ENDED";

    public static class Venue {
        @SerializedName("id") private String id;
        @SerializedName("name") private String name;
        @SerializedName("district") private String district;
        @SerializedName("position") private GeoPointDto position;

        public String getId() { return id; }
        public String getName() { return name; }
        public String getDistrict() { return district; }
        /** Public coordinate of the venue; null for city-wide events. */
        @Nullable public GeoPointDto getPosition() { return position; }
    }

    @SerializedName("id") private String id;
    @SerializedName("title") private String title;
    @SerializedName("summary") private String summary;
    @SerializedName("venue") private Venue venue;
    @SerializedName("destinationId") private String destinationId;
    @SerializedName("startsAt") private String startsAt;
    @SerializedName("endsAt") private String endsAt;
    @SerializedName("timezone") private String timezone;
    @SerializedName("sourceUrl") private String sourceUrl;
    @SerializedName("lastVerifiedAt") private String lastVerifiedAt;
    @SerializedName("status") private String status;

    public String getId() { return id; }
    public String getTitle() { return title; }
    @Nullable public String getSummary() { return summary; }
    @Nullable public Venue getVenue() { return venue; }
    /** Set when the event is linked to a heritage site (then P13 offers "Xem di sản"). */
    @Nullable public String getDestinationId() { return destinationId; }
    public String getStartsAt() { return startsAt; }
    public String getEndsAt() { return endsAt; }
    public String getTimezone() { return timezone; }
    public String getSourceUrl() { return sourceUrl; }
    public String getLastVerifiedAt() { return lastVerifiedAt; }
    public String getStatus() { return status; }

    public boolean isEnded() { return ENDED.equals(status); }

    @Nullable public Instant start() { return parse(startsAt); }
    @Nullable public Instant end() { return parse(endsAt); }
    @Nullable public Instant lastVerified() { return parse(lastVerifiedAt); }

    private static Instant parse(String text) {
        try {
            return text == null ? null : Instant.parse(text);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }
}
