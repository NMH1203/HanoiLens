package vn.edu.usth.hanoilens.modules.recap.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class RecapDtos {

    private RecapDtos() {
    }

    public record DestinationBrief(UUID id, String name) {
    }

    public record RecapPhotoView(UUID photoId, int position, String imageUrl) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RecapView(
            UUID id,
            String type,
            String status,
            String title,
            String note,
            String errorCode,
            DestinationBrief destination,
            Instant periodStart,
            Instant periodEnd,
            String summary,
            int photoCount,
            List<RecapPhotoView> photos,
            Instant createdAt,
            Instant readyAt
    ) {
    }

    /**
     * Partial update payload for {@code PATCH /v1/recaps/{recapId}} ({@code additionalProperties: false},
     * {@code minProperties: 1}). Tracks explicit field presence so empty {@code {}} requests return 422.
     */
    @JsonIgnoreProperties(ignoreUnknown = false)
    public static final class UpdateRecapRequest {

        @Size(max = 120)
        private String title;
        private boolean titleProvided;

        @Size(max = 500)
        private String note;
        private boolean noteProvided;

        @Size(max = 50)
        private List<UUID> photoIds;
        private boolean photoIdsProvided;

        public UpdateRecapRequest() {
        }

        public String getTitle() {
            return title;
        }

        @JsonSetter("title")
        public void setTitle(String title) {
            this.title = title;
            this.titleProvided = true;
        }

        public boolean isTitleProvided() {
            return titleProvided;
        }

        public String getNote() {
            return note;
        }

        @JsonSetter("note")
        public void setNote(String note) {
            this.note = note;
            this.noteProvided = true;
        }

        public boolean isNoteProvided() {
            return noteProvided;
        }

        public List<UUID> getPhotoIds() {
            return photoIds;
        }

        @JsonSetter("photoIds")
        public void setPhotoIds(List<UUID> photoIds) {
            this.photoIds = photoIds;
            this.photoIdsProvided = true;
        }

        public boolean isPhotoIdsProvided() {
            return photoIdsProvided;
        }

        public boolean hasAnyField() {
            return titleProvided || noteProvided || photoIdsProvided;
        }
    }
}
