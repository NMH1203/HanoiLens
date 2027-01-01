package vn.edu.usth.hanoilens.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Typed Retrofit/Gson request and response DTOs for P34/P35/P39 Photo Editor, Stickers, Presets,
 * and Journey Stamp Exports (Tasks T40, T48, T56).
 *
 * <p>Field names strictly mirror {@code backend/openapi.yaml} ({@code additionalProperties: false}).
 */
public final class PhotoEditModels {

    private PhotoEditModels() {
    }

    // ---- LocationPrecision ordering (matches backend PhotoLocationPolicy) ----

    public static final String PRECISION_NONE = "NONE";
    public static final String PRECISION_DISTRICT = "DISTRICT";
    public static final String PRECISION_DESTINATION = "DESTINATION";
    public static final String PRECISION_APPROXIMATE = "APPROXIMATE";
    public static final String PRECISION_EXACT = "EXACT";

    public static final List<String> ORDERED_PRECISIONS = Collections.unmodifiableList(Arrays.asList(
            PRECISION_NONE,
            PRECISION_DISTRICT,
            PRECISION_DESTINATION,
            PRECISION_APPROXIMATE,
            PRECISION_EXACT
    ));

    public static int precisionRank(@Nullable String precision) {
        if (precision == null) {
            return 0;
        }
        switch (precision.trim().toUpperCase(java.util.Locale.ROOT)) {
            case PRECISION_DISTRICT:
                return 1;
            case PRECISION_DESTINATION:
                return 2;
            case PRECISION_APPROXIMATE:
                return 3;
            case PRECISION_EXACT:
                return 4;
            case PRECISION_NONE:
            default:
                return 0;
        }
    }

    /** Returns true iff {@code requested} is permitted under {@code maxAllowed} (no escalation). */
    public static boolean isPrecisionAllowed(@Nullable String requested, @Nullable String maxAllowed) {
        return precisionRank(requested) <= precisionRank(maxAllowed);
    }

    /** Returns all precision levels <= {@code photoPrecision} in ascending order. */
    @NonNull
    public static List<String> allowedPrecisionsFor(@Nullable String photoPrecision) {
        int maxRank = precisionRank(photoPrecision);
        List<String> out = new ArrayList<>();
        for (String p : ORDERED_PRECISIONS) {
            if (precisionRank(p) <= maxRank) {
                out.add(p);
            }
        }
        return out;
    }

    // ---- Stickers & Edit Presets catalogue (GET /v1/stickers, GET /v1/edit-presets) ----

    public static class StickerEntryDto {
        @SerializedName("id")
        private final String id;

        @SerializedName("type")
        private final String type;

        @SerializedName("imageUrl")
        private final String imageUrl;

        @SerializedName("allowsText")
        private final boolean allowsText;

        @SerializedName("landmarkId")
        private final String landmarkId;

        @SerializedName("available")
        private final boolean available;

        public StickerEntryDto(
                @NonNull String id,
                @NonNull String type,
                @Nullable String imageUrl,
                boolean allowsText,
                @Nullable String landmarkId,
                boolean available) {
            this.id = id;
            this.type = type;
            this.imageUrl = imageUrl;
            this.allowsText = allowsText;
            this.landmarkId = landmarkId;
            this.available = available;
        }

        @NonNull
        public String getId() {
            return id;
        }

        @NonNull
        public String getType() {
            return type;
        }

        @Nullable
        public String getImageUrl() {
            return imageUrl;
        }

        public boolean isAllowsText() {
            return allowsText;
        }

        @Nullable
        public String getLandmarkId() {
            return landmarkId;
        }

        public boolean isAvailable() {
            return available;
        }

        @Nullable
        public static StickerEntryDto fromJson(@Nullable JsonObject obj) {
            if (obj == null) {
                return null;
            }
            String id = str(obj, "id");
            String type = str(obj, "type");
            if (id == null || type == null) {
                return null;
            }
            boolean allowsText = bool(obj, "allowsText", false);
            boolean available = bool(obj, "available", true);
            return new StickerEntryDto(
                    id,
                    type,
                    str(obj, "imageUrl"),
                    allowsText,
                    str(obj, "landmarkId"),
                    available
            );
        }
    }

    public static class PresetEntryDto {
        @SerializedName("id")
        private final String id;

        @SerializedName("name")
        private final String name;

        @SerializedName("previewUrl")
        private final String previewUrl;

        public PresetEntryDto(@NonNull String id, @NonNull String name, @Nullable String previewUrl) {
            this.id = id;
            this.name = name;
            this.previewUrl = previewUrl;
        }

        @NonNull
        public String getId() {
            return id;
        }

        @NonNull
        public String getName() {
            return name;
        }

        @Nullable
        public String getPreviewUrl() {
            return previewUrl;
        }

        @Nullable
        public static PresetEntryDto fromJson(@Nullable JsonObject obj) {
            if (obj == null) {
                return null;
            }
            String id = str(obj, "id");
            String name = str(obj, "name");
            if (id == null || name == null) {
                return null;
            }
            return new PresetEntryDto(id, name, str(obj, "previewUrl"));
        }
    }

    public static class EditPresetsDto {
        private final List<PresetEntryDto> colorPresets;
        private final List<PresetEntryDto> captionFonts;

        public EditPresetsDto(
                @NonNull List<PresetEntryDto> colorPresets,
                @NonNull List<PresetEntryDto> captionFonts) {
            this.colorPresets = Collections.unmodifiableList(new ArrayList<>(colorPresets));
            this.captionFonts = Collections.unmodifiableList(new ArrayList<>(captionFonts));
        }

        @NonNull
        public List<PresetEntryDto> getColorPresets() {
            return colorPresets;
        }

        @NonNull
        public List<PresetEntryDto> getCaptionFonts() {
            return captionFonts;
        }

        @NonNull
        public static EditPresetsDto fromJson(@Nullable JsonObject obj) {
            List<PresetEntryDto> colors = new ArrayList<>();
            List<PresetEntryDto> fonts = new ArrayList<>();
            if (obj != null) {
                parsePresetArray(obj, "colorPresets", colors);
                parsePresetArray(obj, "captionFonts", fonts);
            }
            return new EditPresetsDto(colors, fonts);
        }

        private static void parsePresetArray(
                @NonNull JsonObject obj, @NonNull String key, @NonNull List<PresetEntryDto> target) {
            if (!obj.has(key) || !obj.get(key).isJsonArray()) {
                return;
            }
            JsonArray arr = obj.getAsJsonArray(key);
            for (JsonElement el : arr) {
                if (el != null && el.isJsonObject()) {
                    PresetEntryDto entry = PresetEntryDto.fromJson(el.getAsJsonObject());
                    if (entry != null) {
                        target.add(entry);
                    }
                }
            }
        }
    }

    // ---- POST /v1/photos/{photoId}/edits ----

    public static class CropDto {
        @SerializedName("x")
        public final double x;

        @SerializedName("y")
        public final double y;

        @SerializedName("width")
        public final double width;

        @SerializedName("height")
        public final double height;

        public CropDto(double x, double y, double width, double height) {
            double clampedX = clamp(x, 0.0, 0.99);
            double clampedY = clamp(y, 0.0, 0.99);
            double maxW = Math.max(0.01, 1.0 - clampedX);
            double maxH = Math.max(0.01, 1.0 - clampedY);
            this.x = clampedX;
            this.y = clampedY;
            this.width = clamp(width, 0.01, maxW);
            this.height = clamp(height, 0.01, maxH);
        }
    }

    public static class AdjustmentsDto {
        @SerializedName("exposure")
        public final Double exposure;

        @SerializedName("highlights")
        public final Double highlights;

        @SerializedName("shadows")
        public final Double shadows;

        @SerializedName("temperature")
        public final Double temperature;

        public AdjustmentsDto(
                @Nullable Double exposure,
                @Nullable Double highlights,
                @Nullable Double shadows,
                @Nullable Double temperature) {
            this.exposure = exposure == null ? null : clamp(exposure, -1.0, 1.0);
            this.highlights = highlights == null ? null : clamp(highlights, -1.0, 1.0);
            this.shadows = shadows == null ? null : clamp(shadows, -1.0, 1.0);
            this.temperature = temperature == null ? null : clamp(temperature, -1.0, 1.0);
        }
    }

    public static class StickerLayerDto {
        @SerializedName("stickerId")
        public final String stickerId;

        @SerializedName("x")
        public final double x;

        @SerializedName("y")
        public final double y;

        @SerializedName("scale")
        public final double scale;

        @SerializedName("rotationDegrees")
        public final double rotationDegrees;

        @SerializedName("text")
        public final String text;

        public StickerLayerDto(
                @NonNull String stickerId,
                double x,
                double y,
                double scale,
                double rotationDegrees,
                @Nullable String text) {
            this.stickerId = stickerId;
            this.x = clamp(x, 0.0, 1.0);
            this.y = clamp(y, 0.0, 1.0);
            this.scale = clamp(scale, 0.2, 3.0);
            this.rotationDegrees = clamp(rotationDegrees, -180.0, 180.0);
            if (text != null && !text.trim().isEmpty()) {
                String trimmed = text.trim();
                this.text = trimmed.length() > 40 ? trimmed.substring(0, 40) : trimmed;
            } else {
                this.text = null;
            }
        }
    }

    public static class CaptionLayerDto {
        @SerializedName("text")
        public final String text;

        @SerializedName("fontId")
        public final String fontId;

        @SerializedName("color")
        public final String color;

        @SerializedName("backgroundColor")
        @Nullable
        public final String backgroundColor;

        @SerializedName("x")
        public final double x;

        @SerializedName("y")
        public final double y;

        @SerializedName("scale")
        public final double scale;

        @SerializedName("rotationDegrees")
        public final double rotationDegrees;

        public CaptionLayerDto(
                @NonNull String text,
                @NonNull String fontId,
                @Nullable String color,
                double x,
                double y,
                double scale,
                double rotationDegrees) {
            this(text, fontId, color, null, x, y, scale, rotationDegrees);
        }

        public CaptionLayerDto(
                @NonNull String text,
                @NonNull String fontId,
                @Nullable String color,
                @Nullable String backgroundColor,
                double x,
                double y,
                double scale,
                double rotationDegrees) {
            String trimmed = text.trim();
            this.text = trimmed.length() > 80 ? trimmed.substring(0, 80) : trimmed;
            this.fontId = fontId;
            this.color = (color != null && color.matches("^#[0-9A-Fa-f]{6}$")) ? color : "#FFF8F1";
            this.backgroundColor = (backgroundColor != null && backgroundColor.matches("^#[0-9A-Fa-f]{6}$"))
                    ? backgroundColor : null;
            this.x = clamp(x, 0.0, 1.0);
            this.y = clamp(y, 0.0, 1.0);
            this.scale = clamp(scale, 0.2, 3.0);
            this.rotationDegrees = clamp(rotationDegrees, -180.0, 180.0);
        }

        /**
         * Returns a curated high-contrast rounded-box backdrop hex matched to the caption text color
         * (e.g. Cream on ink-black, Red on imperial gold, Black on warm cream).
         */
        @NonNull
        public static String pairedBackgroundFor(@Nullable String textColorHex) {
            if (textColorHex == null) {
                return "#1F1B17";
            }
            String upper = textColorHex.trim().toUpperCase(java.util.Locale.ROOT);
            switch (upper) {
                case "#FFF8F1": // Cream -> Ink black
                    return "#1F1B17";
                case "#FFFFFF": // White -> Charcoal black
                    return "#1A1A1A";
                case "#1F1B17": // Black -> Warm cream
                    return "#FFF8F1";
                case "#A63A2A": // Heritage red -> Imperial gold
                    return "#F4D37B";
                case "#D9A441": // Gold -> Deep lacquer dark
                    return "#231B15";
                case "#2D6A5C": // Jade green -> Soft parchment cream
                    return "#F6EFE2";
                default:
                    return "#1F1B17";
            }
        }
    }

    public static class PhotoEditRequest {
        @SerializedName("crop")
        public final CropDto crop;

        @SerializedName("rotationDegrees")
        public final Double rotationDegrees;

        @SerializedName("adjustments")
        public final AdjustmentsDto adjustments;

        @SerializedName("colorPreset")
        public final String colorPreset;

        @SerializedName("stickers")
        public final List<StickerLayerDto> stickers;

        @SerializedName("captions")
        public final List<CaptionLayerDto> captions;

        public PhotoEditRequest(
                @Nullable CropDto crop,
                @Nullable Double rotationDegrees,
                @Nullable AdjustmentsDto adjustments,
                @Nullable String colorPreset,
                @Nullable List<StickerLayerDto> stickers,
                @Nullable List<CaptionLayerDto> captions) {
            this.crop = crop;
            this.rotationDegrees = rotationDegrees == null ? null : clamp(rotationDegrees, -180.0, 180.0);
            this.adjustments = adjustments;
            this.colorPreset = (colorPreset != null && !colorPreset.trim().isEmpty()) ? colorPreset.trim() : null;
            this.stickers = (stickers != null && !stickers.isEmpty()) ? new ArrayList<>(stickers) : null;
            this.captions = (captions != null && !captions.isEmpty()) ? new ArrayList<>(captions) : null;
        }
    }

    // ---- POST /v1/photos/{photoId}/exports & GET /v1/exports/{exportId} ----

    public static final String STYLE_MINIMALIST = "MINIMALIST";
    public static final String STYLE_POSTCARD = "POSTCARD";
    public static final String STYLE_FILM_BORDER = "FILM_BORDER";
    public static final String STYLE_HERITAGE_MONOGRAM = "HERITAGE_MONOGRAM";
    public static final String STYLE_MAP_STAMP = "MAP_STAMP";
    public static final String STYLE_WEATHER = "WEATHER";

    public static final String FIELD_DESTINATION = "DESTINATION";
    public static final String FIELD_DISTRICT = "DISTRICT";
    public static final String FIELD_CAPTURED_AT = "CAPTURED_AT";
    public static final String FIELD_WEATHER = "WEATHER";

    public static class PhotoExportRequest {
        @SerializedName("sourceVariantId")
        public final String sourceVariantId;

        @SerializedName("style")
        public final String style;

        @SerializedName("fields")
        public final List<String> fields;

        @SerializedName("locationPrecision")
        public final String locationPrecision;

        @SerializedName("format")
        public final String format;

        @SerializedName("quality")
        public final int quality;

        public PhotoExportRequest(
                @Nullable String sourceVariantId,
                @NonNull String style,
                @Nullable List<String> fields,
                @NonNull String locationPrecision,
                int quality) {
            this.sourceVariantId = (sourceVariantId != null && !sourceVariantId.trim().isEmpty())
                    ? sourceVariantId.trim() : null;
            this.style = style;
            this.fields = fields == null ? Collections.emptyList() : new ArrayList<>(fields);
            this.locationPrecision = locationPrecision;
            this.format = "JPEG";
            this.quality = Math.max(1, Math.min(100, quality));
        }
    }

    public static class ExportStatusDto {
        public static final String STATUS_PENDING = "PENDING";
        public static final String STATUS_PROCESSING = "PROCESSING";
        public static final String STATUS_READY = "READY";
        public static final String STATUS_FAILED = "FAILED";

        private final String id;
        private final String status;
        private final String statusUrl;
        private final String downloadUrl;
        private final String expiresAt;

        public ExportStatusDto(
                @NonNull String id,
                @NonNull String status,
                @Nullable String statusUrl,
                @Nullable String downloadUrl,
                @Nullable String expiresAt) {
            this.id = id;
            this.status = status;
            this.statusUrl = statusUrl;
            this.downloadUrl = downloadUrl;
            this.expiresAt = expiresAt;
        }

        @NonNull
        public String getId() {
            return id;
        }

        @NonNull
        public String getStatus() {
            return status;
        }

        @Nullable
        public String getStatusUrl() {
            return statusUrl;
        }

        /** Short-lived presigned GET URL; NEVER log this value. */
        @Nullable
        public String getDownloadUrl() {
            return downloadUrl;
        }

        @Nullable
        public String getExpiresAt() {
            return expiresAt;
        }

        @Nullable
        public static ExportStatusDto fromJson(@Nullable JsonObject obj) {
            if (obj == null) {
                return null;
            }
            String id = str(obj, "id");
            String status = str(obj, "status");
            if (id == null || status == null) {
                return null;
            }
            String dl = str(obj, "downloadUrl");
            if (dl != null && !(dl.startsWith("https://") || dl.startsWith("http://"))) {
                dl = null;
            }
            return new ExportStatusDto(id, status, str(obj, "statusUrl"), dl, str(obj, "expiresAt"));
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    @Nullable
    private static String str(@NonNull JsonObject obj, @NonNull String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return null;
        }
        try {
            return obj.get(key).getAsString();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean bool(@NonNull JsonObject obj, @NonNull String key, boolean fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return fallback;
        }
        try {
            return obj.get(key).getAsBoolean();
        } catch (Exception ignored) {
            return fallback;
        }
    }
}
