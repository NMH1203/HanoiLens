package vn.edu.usth.hanoilens.modules.recap.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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

    // ---- Journey Albums & Album Exports (Task T49) ----

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record CreateAlbumRequest(
            @NotBlank @Size(min = 1, max = 120) String title,
            @NotEmpty @Size(min = 1, max = 10) List<String> visitIds,
            @NotEmpty @Size(min = 1, max = 50) List<String> photoIds,
            @NotBlank String layout,
            @NotBlank String locationPrecision
    ) {
        @JsonAnySetter
        void rejectUnknown(String name, Object value) {
            throw new IllegalArgumentException("Unknown property: " + name);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public static final class UpdateAlbumRequest {

        @Size(min = 1, max = 120)
        private String title;
        private boolean titleProvided;

        private String layout;
        private boolean layoutProvided;

        @Size(min = 1, max = 50)
        private List<String> photoIds;
        private boolean photoIdsProvided;

        public UpdateAlbumRequest() {
        }

        @JsonAnySetter
        public void rejectUnknown(String name, Object value) {
            throw new IllegalArgumentException("Unknown property: " + name);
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

        public String getLayout() {
            return layout;
        }

        @JsonSetter("layout")
        public void setLayout(String layout) {
            this.layout = layout;
            this.layoutProvided = true;
        }

        public boolean isLayoutProvided() {
            return layoutProvided;
        }

        public List<String> getPhotoIds() {
            return photoIds;
        }

        @JsonSetter("photoIds")
        public void setPhotoIds(List<String> photoIds) {
            this.photoIds = photoIds;
            this.photoIdsProvided = true;
        }

        public boolean isPhotoIdsProvided() {
            return photoIdsProvided;
        }

        public boolean hasAnyField() {
            return titleProvided || layoutProvided || photoIdsProvided;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record AlbumExportRequest(
            @NotBlank String format
    ) {
        @JsonAnySetter
        void rejectUnknown(String name, Object value) {
            throw new IllegalArgumentException("Unknown property: " + name);
        }
    }

    public record AlbumCreatedView(
            UUID id,
            String kind,
            String status,
            String statusUrl
    ) {
    }

    public record DestinationNameOnly(String name) {
    }

    public record AlbumSectionPhotoView(UUID photoId, String imageUrl) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AlbumSectionView(
            DestinationNameOnly destination,
            Instant capturedAt,
            List<AlbumSectionPhotoView> photos
    ) {
    }

    public record PhotoSummaryView(
            UUID id,
            String status,
            Instant capturedAt,
            String thumbnailUrl
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AlbumView(
            UUID id,
            String kind,
            String title,
            String status,
            String layout,
            String locationPrecision,
            List<UUID> visitIds,
            List<PhotoSummaryView> photos,
            List<AlbumSectionView> sections,
            Instant createdAt
    ) {
    }
}
