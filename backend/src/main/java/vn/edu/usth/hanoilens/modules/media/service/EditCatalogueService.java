package vn.edu.usth.hanoilens.modules.media.service;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.StampCatalogueApi;
import vn.edu.usth.hanoilens.modules.destination.StampCatalogueApi.DestinationStamps;
import vn.edu.usth.hanoilens.modules.destination.StampCatalogueApi.StampRef;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.config.S3Properties;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.EditPresetsResponse;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PresetEntryDto;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.StickerEntryDto;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;

/**
 * Provides the photo editor sticker catalogue (including per-user unlocked landmark stamps) and
 * curated nostalgic colour presets + Vietnamese-capable caption fonts (API.md §8, Task T48).
 *
 * <p>Catalogue URLs and server-side rendering share the same bundled static resources under
 * {@code static/media/} and the same landmark stamp artwork metadata so the editor preview and
 * rendered variant remain consistent.
 */
@Service
public class EditCatalogueService {

    public static final String LANDMARK_STAMP_PREFIX = "stk_stamp_";

    public static final String PRESET_HANOI_FILM = "HANOI_FILM";
    public static final String PRESET_SEPIA_1990 = "SEPIA_1990";
    public static final String PRESET_FADED_POSTCARD = "FADED_POSTCARD";

    public static final String FONT_HANDWRITING_BRUSH = "fnt_handwriting_brush";
    public static final String FONT_HANDWRITING_PEN = "fnt_handwriting_pen";
    public static final String FONT_SANS_CLEAN = "fnt_sans_clean";
    public static final String FONT_HERITAGE_SERIF = "fnt_heritage_serif";
    public static final String FONT_POSTMARK_MONO = "fnt_postmark_mono";

    public static final String DEFAULT_STAMP_RESOURCE = "static/media/stickers/stk_stamp_template.png";
    private static final String DEFAULT_FALLBACK_BASE_URL = "http://localhost:8080/media";

    public record ResolvedSticker(
            String id,
            String type,
            boolean allowsText,
            UUID landmarkId,
            String label,
            String artworkSourceUri,
            String fallbackClasspathResource
    ) {
    }

    private record BuiltInStickerDef(
            String id,
            String type,
            boolean allowsText,
            String assetPath,
            String classpathResource
    ) {
    }

    private record PresetDef(String id, String name, String assetPath) {
    }

    private record FontDef(String id, String name, String assetPath, String classpathResource) {
    }

    private static final Map<String, BuiltInStickerDef> BUILT_IN_STICKERS = new LinkedHashMap<>();
    private static final Map<String, PresetDef> COLOR_PRESETS = new LinkedHashMap<>();
    private static final Map<String, FontDef> CAPTION_FONTS = new LinkedHashMap<>();

    static {
        registerSticker(new BuiltInStickerDef(
                "stk_postmark_hanoi", "POSTMARK", false,
                "/stickers/stk_postmark_hanoi.png", "static/media/stickers/stk_postmark_hanoi.png"));
        registerSticker(new BuiltInStickerDef(
                "stk_date", "DATE", true,
                "/stickers/stk_date.png", "static/media/stickers/stk_date.png"));
        registerSticker(new BuiltInStickerDef(
                "stk_text_hanoi_heart", "TEXT", true,
                "/stickers/stk_text_hanoi_heart.png", "static/media/stickers/stk_text_hanoi_heart.png"));
        registerSticker(new BuiltInStickerDef(
                "stk_heart_red", "HEART", false,
                "/stickers/stk_heart_red.png", "static/media/stickers/stk_heart_red.png"));
        registerSticker(new BuiltInStickerDef(
                "stk_badge_explorer", "BADGE", false,
                "/stickers/stk_badge_explorer.png", "static/media/stickers/stk_badge_explorer.png"));

        registerPreset(new PresetDef(PRESET_HANOI_FILM, "Hanoi Film", "/presets/hanoi-film.jpg"));
        registerPreset(new PresetDef(PRESET_SEPIA_1990, "Sepia 1990", "/presets/sepia-1990.jpg"));
        registerPreset(new PresetDef(PRESET_FADED_POSTCARD, "Faded Postcard", "/presets/faded-postcard.jpg"));

        // Genuine SIL OFL handwriting fonts + sans/serif/mono, all verified for full Vietnamese diacritics.
        registerFont(new FontDef(
                FONT_HANDWRITING_BRUSH, "Handwriting Brush",
                "/fonts/handwriting-brush.png", "media/fonts/Pacifico-Regular.ttf"));
        registerFont(new FontDef(
                FONT_HANDWRITING_PEN, "Handwriting Pen",
                "/fonts/handwriting-pen.png", "media/fonts/PatrickHand-Regular.ttf"));
        registerFont(new FontDef(
                FONT_SANS_CLEAN, "Clean Sans",
                "/fonts/sans-clean.png", "media/fonts/DroidSans.ttf"));
        registerFont(new FontDef(
                FONT_HERITAGE_SERIF, "Heritage Serif",
                "/fonts/heritage-serif.png", "media/fonts/DroidSerif-Bold.ttf"));
        registerFont(new FontDef(
                FONT_POSTMARK_MONO, "Postmark Mono",
                "/fonts/postmark-mono.png", "media/fonts/JetBrainsMono-Regular.ttf"));
    }

    private static void registerSticker(BuiltInStickerDef def) {
        BUILT_IN_STICKERS.put(def.id(), def);
    }

    private static void registerPreset(PresetDef def) {
        COLOR_PRESETS.put(def.id(), def);
    }

    private static void registerFont(FontDef def) {
        CAPTION_FONTS.put(def.id(), def);
    }

    private final StampCatalogueApi stampCatalogueApi;
    private final VisitApi visitApi;
    private final MediaProperties mediaProperties;
    private final S3StorageAdapter storageAdapter;
    private final S3Properties s3Properties;

    public EditCatalogueService(
            StampCatalogueApi stampCatalogueApi,
            VisitApi visitApi,
            MediaProperties mediaProperties,
            S3StorageAdapter storageAdapter,
            S3Properties s3Properties) {
        this.stampCatalogueApi = stampCatalogueApi;
        this.visitApi = visitApi;
        this.mediaProperties = mediaProperties;
        this.storageAdapter = storageAdapter;
        this.s3Properties = s3Properties;
    }

    @Transactional
    public List<StickerEntryDto> listStickers(UUID userId) {
        return listStickers(userId, effectiveBaseUrl(null));
    }

    /**
     * Lists built-in decorative stickers plus all published landmark stamp stickers, computing
     * {@code available} against the caller's unlocked landmarks across every visit.
     */
    @Transactional
    public List<StickerEntryDto> listStickers(UUID userId, String requestAssetBaseUrl) {
        String baseUrl = effectiveBaseUrl(requestAssetBaseUrl);
        Set<UUID> unlockedLandmarkIds = visitApi.findAllUnlockedLandmarkIds(userId);
        List<StickerEntryDto> result = new ArrayList<>();

        for (BuiltInStickerDef def : BUILT_IN_STICKERS.values()) {
            result.add(new StickerEntryDto(
                    def.id(),
                    def.type(),
                    baseUrl + def.assetPath(),
                    def.allowsText(),
                    null,
                    true));
        }

        List<DestinationStamps> destinations = stampCatalogueApi.catalogue();
        for (DestinationStamps dst : destinations) {
            if (dst.landmarkStamps() == null) {
                continue;
            }
            for (StampRef stamp : dst.landmarkStamps()) {
                if (stamp.landmarkId() == null) {
                    continue;
                }
                result.add(new StickerEntryDto(
                        landmarkStickerId(stamp.landmarkId()),
                        "STAMP",
                        resolveStampCatalogueUrl(stamp.artworkUrl(), baseUrl),
                        false,
                        stamp.landmarkId(),
                        unlockedLandmarkIds.contains(stamp.landmarkId())));
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public EditPresetsResponse listEditPresets() {
        return listEditPresets(effectiveBaseUrl(null));
    }

    @Transactional(readOnly = true)
    public EditPresetsResponse listEditPresets(String requestAssetBaseUrl) {
        String baseUrl = effectiveBaseUrl(requestAssetBaseUrl);
        List<PresetEntryDto> colorPresets = COLOR_PRESETS.values().stream()
                .map(p -> new PresetEntryDto(p.id(), p.name(), baseUrl + p.assetPath()))
                .toList();
        List<PresetEntryDto> captionFonts = CAPTION_FONTS.values().stream()
                .map(f -> new PresetEntryDto(f.id(), f.name(), baseUrl + f.assetPath()))
                .toList();
        return new EditPresetsResponse(colorPresets, captionFonts);
    }

    public boolean isValidColorPreset(String presetId) {
        return presetId != null && COLOR_PRESETS.containsKey(presetId);
    }

    public Optional<String> resolveCaptionFontResource(String fontId) {
        if (fontId == null) {
            return Optional.empty();
        }
        FontDef def = CAPTION_FONTS.get(fontId);
        return def == null ? Optional.empty() : Optional.of(def.classpathResource());
    }

    public List<String> allCaptionFontIds() {
        return List.copyOf(CAPTION_FONTS.keySet());
    }

    /**
     * Resolves a sticker ID from an edit recipe into either a built-in decorative sticker or a
     * verified published landmark stamp carrying the same artwork source URI advertised in
     * {@link #listStickers}. Returns empty if the sticker ID is unknown.
     */
    @Transactional
    public Optional<ResolvedSticker> resolveSticker(String stickerId) {
        if (stickerId == null || stickerId.isBlank()) {
            return Optional.empty();
        }
        BuiltInStickerDef builtIn = BUILT_IN_STICKERS.get(stickerId);
        if (builtIn != null) {
            return Optional.of(new ResolvedSticker(
                    builtIn.id(),
                    builtIn.type(),
                    builtIn.allowsText(),
                    null,
                    null,
                    null,
                    builtIn.classpathResource()));
        }
        if (stickerId.startsWith(LANDMARK_STAMP_PREFIX)) {
            String rawUuid = stickerId.substring(LANDMARK_STAMP_PREFIX.length());
            UUID landmarkId;
            try {
                landmarkId = UUID.fromString(rawUuid);
            } catch (IllegalArgumentException ex) {
                return Optional.empty();
            }
            return stampCatalogueApi.landmarkStamp(landmarkId)
                    .map(stamp -> new ResolvedSticker(
                            stickerId,
                            "STAMP",
                            false,
                            landmarkId,
                            stamp.name(),
                            stamp.artworkUrl(),
                            DEFAULT_STAMP_RESOURCE));
        }
        return Optional.empty();
    }

    public static String landmarkStickerId(UUID landmarkId) {
        return LANDMARK_STAMP_PREFIX + landmarkId;
    }

    String effectiveBaseUrl(String requestAssetBaseUrl) {
        String configured = mediaProperties.getPublicAssetBaseUrl();
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        if (requestAssetBaseUrl != null && !requestAssetBaseUrl.isBlank()) {
            String trimmed = requestAssetBaseUrl.trim();
            return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
        }
        return DEFAULT_FALLBACK_BASE_URL;
    }

    private String resolveStampCatalogueUrl(String artworkUrl, String baseUrl) {
        if (artworkUrl != null && !artworkUrl.isBlank()) {
            String trimmed = artworkUrl.trim();
            if (trimmed.startsWith("s3://")) {
                String signed = storageAdapter.toPresignedGetUrl(
                        trimmed, s3Properties.getPresignedExpiryDuration());
                if (signed != null && !signed.isBlank() && !signed.startsWith("s3://")) {
                    return signed;
                }
            } else if (trimmed.startsWith("/media/")) {
                String relative = trimmed.substring("/media".length());
                return baseUrl + relative;
            } else {
                try {
                    URI uri = URI.create(trimmed);
                    if (uri.isAbsolute() && ("http".equalsIgnoreCase(uri.getScheme())
                            || "https".equalsIgnoreCase(uri.getScheme()))) {
                        return uri.toString();
                    }
                } catch (IllegalArgumentException ignored) {
                    // Fall back to bundled template below.
                }
            }
        }
        return baseUrl + "/stickers/stk_stamp_template.png";
    }
}
