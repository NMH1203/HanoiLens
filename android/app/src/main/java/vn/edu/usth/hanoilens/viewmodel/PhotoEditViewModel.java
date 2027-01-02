package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.google.gson.Gson;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.PhotoDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.AdjustmentsDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.CaptionLayerDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.CropDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.EditPresetsDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.PhotoEditRequest;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.PresetEntryDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.StickerEntryDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.StickerLayerDto;
import vn.edu.usth.hanoilens.data.repository.PhotoMediaRepository;
import vn.edu.usth.hanoilens.data.repository.PhotoMediaRepository.ApiError;
import vn.edu.usth.hanoilens.util.ImageFilterHelper;

/**
 * ViewModel for P35 Photo Editor (Task T56):
 * <ul>
 *   <li>Loads stickers ({@code GET /v1/stickers}) and nostalgic presets/fonts ({@code GET /v1/edit-presets}).</li>
 *   <li>Maintains an Undo/Redo stack over immutable {@link EditState} snapshots.</li>
 *   <li>Saves offline drafts to {@link SharedPreferences} when saving fails due to network loss (N4).</li>
 *   <li>Submits {@code POST /v1/photos/{photoId}/edits} with {@code Idempotency-Key} and polls
 *       {@code GET /v1/photos/{photoId}} ({@code 1->2->4->8s}) until the {@code EDIT} variant is {@code READY}.</li>
 * </ul>
 */
public class PhotoEditViewModel extends AndroidViewModel {

    public static final int MAX_STICKERS = 20;
    public static final int MAX_CAPTIONS = 5;
    private static final String DRAFT_PREFS = "hanoilens_edit_drafts";
    private static final Gson GSON = new Gson();

    public static final class EditState {
        @Nullable
        public final CropDto crop;
        public final float rotationDegrees;
        public final float exposure;
        public final float highlights;
        public final float shadows;
        public final float temperature;
        @NonNull
        public final String colorPreset;
        @NonNull
        public final List<StickerLayerDto> stickers;
        @NonNull
        public final List<CaptionLayerDto> captions;

        public EditState(
                @Nullable CropDto crop,
                float rotationDegrees,
                float exposure,
                float highlights,
                float shadows,
                float temperature,
                @Nullable String colorPreset,
                @NonNull List<StickerLayerDto> stickers,
                @NonNull List<CaptionLayerDto> captions) {
            this.crop = crop;
            this.rotationDegrees = rotationDegrees;
            this.exposure = exposure;
            this.highlights = highlights;
            this.shadows = shadows;
            this.temperature = temperature;
            this.colorPreset = colorPreset == null ? "" : colorPreset;
            this.stickers = Collections.unmodifiableList(new ArrayList<>(stickers));
            this.captions = Collections.unmodifiableList(new ArrayList<>(captions));
        }

        @NonNull
        public static EditState initial() {
            return new EditState(null, 0f, 0f, 0f, 0f, 0f, "", Collections.emptyList(), Collections.emptyList());
        }

        public boolean hasAnyEdit() {
            return crop != null
                    || Math.abs(rotationDegrees) > 0.01f
                    || Math.abs(exposure) > 0.01f
                    || Math.abs(highlights) > 0.01f
                    || Math.abs(shadows) > 0.01f
                    || Math.abs(temperature) > 0.01f
                    || !colorPreset.isEmpty()
                    || !stickers.isEmpty()
                    || !captions.isEmpty();
        }

        @NonNull
        public PhotoEditRequest toRequest() {
            boolean hasAdj = Math.abs(exposure) > 0.01f
                    || Math.abs(highlights) > 0.01f
                    || Math.abs(shadows) > 0.01f
                    || Math.abs(temperature) > 0.01f;
            AdjustmentsDto adj = hasAdj
                    ? new AdjustmentsDto((double) exposure, (double) highlights, (double) shadows, (double) temperature)
                    : null;
            Double rot = Math.abs(rotationDegrees) > 0.01f ? (double) rotationDegrees : null;
            // Backend PhotoEditRenderer applies crop before rotation; convert rotated UI crop to unrotated space
            CropDto serverCrop = crop == null ? null : cropToUnrotatedSpace(crop, rotationDegrees);
            return new PhotoEditRequest(
                    serverCrop,
                    rot,
                    adj,
                    colorPreset.isEmpty() ? null : colorPreset,
                    stickers.isEmpty() ? null : stickers,
                    captions.isEmpty() ? null : captions);
        }

        @NonNull
        public static EditState fromRequest(@NonNull PhotoEditRequest req) {
            float rot = req.rotationDegrees == null ? 0f : req.rotationDegrees.floatValue();
            float exp = req.adjustments != null && req.adjustments.exposure != null ? req.adjustments.exposure.floatValue() : 0f;
            float hi = req.adjustments != null && req.adjustments.highlights != null ? req.adjustments.highlights.floatValue() : 0f;
            float sh = req.adjustments != null && req.adjustments.shadows != null ? req.adjustments.shadows.floatValue() : 0f;
            float tmp = req.adjustments != null && req.adjustments.temperature != null ? req.adjustments.temperature.floatValue() : 0f;
            CropDto uiCrop = req.crop == null ? null : cropToRotatedSpace(req.crop, rot);
            return new EditState(
                    uiCrop,
                    rot,
                    exp,
                    hi,
                    sh,
                    tmp,
                    req.colorPreset,
                    req.stickers != null ? req.stickers : Collections.emptyList(),
                    req.captions != null ? req.captions : Collections.emptyList());
        }
    }

    public enum SaveState {
        IDLE,
        SAVING,
        READY,
        ERROR
    }

    private final PhotoMediaRepository repository;
    private final SharedPreferences draftPrefs;
    private final MutableLiveData<EditState> editState = new MutableLiveData<>(EditState.initial());
    private final MutableLiveData<Boolean> canUndo = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> canRedo = new MutableLiveData<>(false);
    private final MutableLiveData<List<StickerEntryDto>> stickersCatalogue = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<EditPresetsDto> presetsCatalogue;
    private final MutableLiveData<SaveState> saveState = new MutableLiveData<>(SaveState.IDLE);
    private final MutableLiveData<PhotoDto> savedPhoto = new MutableLiveData<>();
    private final MutableLiveData<ApiError> saveError = new MutableLiveData<>();
    private final MutableLiveData<Boolean> draftRestoredEvent = new MutableLiveData<>(false);

    private final Deque<EditState> undoStack = new ArrayDeque<>();
    private final Deque<EditState> redoStack = new ArrayDeque<>();
    private final List<Future<?>> activeTasks = new CopyOnWriteArrayList<>();

    private String currentPhotoId = "";
    private volatile String activeIdempotencyKey = null;
    private boolean initialized = false;

    public PhotoEditViewModel(@NonNull Application application) {
        super(application);
        this.repository = new PhotoMediaRepository(application);
        this.draftPrefs = application.getSharedPreferences(DRAFT_PREFS, Context.MODE_PRIVATE);
        this.presetsCatalogue = new MutableLiveData<>(defaultPresets(application));
    }

    public LiveData<EditState> getEditState() {
        return editState;
    }

    public LiveData<Boolean> getCanUndo() {
        return canUndo;
    }

    public LiveData<Boolean> getCanRedo() {
        return canRedo;
    }

    public LiveData<List<StickerEntryDto>> getStickersCatalogue() {
        return stickersCatalogue;
    }

    public LiveData<EditPresetsDto> getPresetsCatalogue() {
        return presetsCatalogue;
    }

    public LiveData<SaveState> getSaveState() {
        return saveState;
    }

    public LiveData<PhotoDto> getSavedPhoto() {
        return savedPhoto;
    }

    public void consumeSavedPhoto() {
        savedPhoto.setValue(null);
    }

    public LiveData<ApiError> getSaveError() {
        return saveError;
    }

    public void consumeSaveError() {
        saveError.setValue(null);
    }

    public LiveData<Boolean> getDraftRestoredEvent() {
        return draftRestoredEvent;
    }

    public void consumeDraftRestoredEvent() {
        draftRestoredEvent.setValue(false);
    }

    /** Initializes editor state once per ViewModel lifecycle so rotation preserves in-progress edits. */
    public void initIfNeeded(@NonNull String photoId) {
        if (initialized || photoId.trim().isEmpty()) {
            return;
        }
        init(photoId);
    }

    public void init(@NonNull String photoId) {
        this.initialized = true;
        this.currentPhotoId = photoId;
        restoreDraftIfPresent(photoId);
        loadCatalogues();
    }

    private void loadCatalogues() {
        track(repository.getStickers(new PhotoMediaRepository.ResultCallback<>() {
            @Override
            public void onSuccess(@NonNull List<StickerEntryDto> data) {
                stickersCatalogue.postValue(data);
            }

            @Override
            public void onError(@NonNull ApiError error) {
                // Keep empty/cached catalogue gracefully.
            }
        }));
        track(repository.getEditPresets(new PhotoMediaRepository.ResultCallback<>() {
            @Override
            public void onSuccess(@NonNull EditPresetsDto data) {
                if (!data.getColorPresets().isEmpty() || !data.getCaptionFonts().isEmpty()) {
                    presetsCatalogue.postValue(data);
                }
            }

            @Override
            public void onError(@NonNull ApiError error) {
                // Retain built-in default presets & fonts.
            }
        }));
    }

    public void setColorPreset(@NonNull String presetId) {
        EditState cur = current();
        if (cur.colorPreset.equals(presetId)) return;
        pushState(new EditState(cur.crop, cur.rotationDegrees, cur.exposure, cur.highlights,
                cur.shadows, cur.temperature, presetId, cur.stickers, cur.captions));
    }

    public void setCrop(@Nullable CropDto crop) {
        EditState cur = current();
        pushState(new EditState(crop, cur.rotationDegrees, cur.exposure, cur.highlights,
                cur.shadows, cur.temperature, cur.colorPreset, cur.stickers, cur.captions));
    }

    public void rotateBy(float deltaDegrees) {
        EditState cur = current();
        float next = normalizeRotation(cur.rotationDegrees + deltaDegrees);
        CropDto rotatedCrop = cur.crop == null ? null : cropToRotatedSpace(cur.crop, deltaDegrees);
        pushState(new EditState(rotatedCrop, next, cur.exposure, cur.highlights,
                cur.shadows, cur.temperature, cur.colorPreset, cur.stickers, cur.captions));
    }

    /** Atomically rotates and updates the crop rectangle (e.g., keeping a locked aspect ratio valid). */
    public void rotateByWithCrop(float deltaDegrees, @Nullable CropDto newCrop) {
        EditState cur = current();
        float next = normalizeRotation(cur.rotationDegrees + deltaDegrees);
        pushState(new EditState(newCrop, next, cur.exposure, cur.highlights,
                cur.shadows, cur.temperature, cur.colorPreset, cur.stickers, cur.captions));
    }

    public static float normalizeRotation(float degrees) {
        float norm = ((degrees + 180f) % 360f + 360f) % 360f - 180f;
        return Math.abs(norm + 180f) < 0.01f ? 180f : norm;
    }

    /** Maps a normalized crop rect from rotated UI coordinates to unrotated photo coordinates for backend. */
    @NonNull
    public static CropDto cropToUnrotatedSpace(@NonNull CropDto crop, float rotationDegrees) {
        int q = Math.floorMod(Math.round(rotationDegrees / 90f), 4);
        switch (q) {
            case 1: // +90 CW inverse
                return new CropDto(crop.y, 1.0 - crop.x - crop.width, crop.height, crop.width);
            case 2: // 180 inverse
                return new CropDto(1.0 - crop.x - crop.width, 1.0 - crop.y - crop.height, crop.width, crop.height);
            case 3: // -90 (270 CW) inverse
                return new CropDto(1.0 - crop.y - crop.height, crop.x, crop.height, crop.width);
            case 0:
            default:
                return crop;
        }
    }

    /** Maps a normalized crop rect from unrotated photo coordinates into rotated UI coordinates. */
    @NonNull
    public static CropDto cropToRotatedSpace(@NonNull CropDto crop, float rotationDegrees) {
        int q = Math.floorMod(Math.round(rotationDegrees / 90f), 4);
        switch (q) {
            case 1: // +90 CW forward
                return new CropDto(1.0 - crop.y - crop.height, crop.x, crop.height, crop.width);
            case 2: // 180 forward
                return new CropDto(1.0 - crop.x - crop.width, 1.0 - crop.y - crop.height, crop.width, crop.height);
            case 3: // -90 (270 CW) forward
                return new CropDto(crop.y, 1.0 - crop.x - crop.width, crop.height, crop.width);
            case 0:
            default:
                return crop;
        }
    }

    /** Computes a centered normalized crop rect for {@code targetAspect} on a photo rotated by {@code rotationDegrees}. */
    @NonNull
    public static CropDto computeCenteredCrop(int bitmapWidth, int bitmapHeight, float rotationDegrees, float targetAspect) {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || targetAspect <= 0f) {
            return new CropDto(0.1, 0.1, 0.8, 0.8);
        }
        boolean swapped = Math.abs(Math.round(rotationDegrees) % 180) == 90;
        float bw = swapped ? bitmapHeight : bitmapWidth;
        float bh = swapped ? bitmapWidth : bitmapHeight;
        float imgAspect = bw / Math.max(1f, bh);
        double w;
        double h;
        if (imgAspect > targetAspect) {
            h = 1.0;
            w = Math.min(1.0, targetAspect / imgAspect);
        } else {
            w = 1.0;
            h = Math.min(1.0, imgAspect / targetAspect);
        }
        double x = (1.0 - w) / 2.0;
        double y = (1.0 - h) / 2.0;
        return new CropDto(x, y, w, h);
    }

    public void setAdjustments(float exposure, float highlights, float shadows, float temperature) {
        EditState cur = current();
        pushState(new EditState(cur.crop, cur.rotationDegrees, exposure, highlights,
                shadows, temperature, cur.colorPreset, cur.stickers, cur.captions));
    }

    public void resetCropAndRotation() {
        EditState cur = current();
        pushState(new EditState(null, 0f, cur.exposure, cur.highlights,
                cur.shadows, cur.temperature, cur.colorPreset, cur.stickers, cur.captions));
    }

    public void resetAdjustments() {
        EditState cur = current();
        if (Math.abs(cur.exposure) < 0.001f
                && Math.abs(cur.highlights) < 0.001f
                && Math.abs(cur.shadows) < 0.001f
                && Math.abs(cur.temperature) < 0.001f) {
            return;
        }
        pushState(new EditState(cur.crop, cur.rotationDegrees, 0f, 0f,
                0f, 0f, cur.colorPreset, cur.stickers, cur.captions));
    }

    public boolean addSticker(@NonNull StickerEntryDto entry, @Nullable String optionalText) {
        EditState cur = current();
        if (cur.stickers.size() >= MAX_STICKERS) {
            return false;
        }
        List<StickerLayerDto> next = new ArrayList<>(cur.stickers);
        next.add(new StickerLayerDto(entry.getId(), 0.78, 0.22, 1.0, -4.0, optionalText));
        pushState(new EditState(cur.crop, cur.rotationDegrees, cur.exposure, cur.highlights,
                cur.shadows, cur.temperature, cur.colorPreset, next, cur.captions));
        return true;
    }

    public void updateStickerTransform(int index, double nx, double ny, double scale, double rotationDeg) {
        EditState cur = current();
        if (index < 0 || index >= cur.stickers.size()) return;
        List<StickerLayerDto> next = new ArrayList<>(cur.stickers);
        StickerLayerDto old = next.get(index);
        next.set(index, new StickerLayerDto(old.stickerId, nx, ny, scale, rotationDeg, old.text));
        pushState(new EditState(cur.crop, cur.rotationDegrees, cur.exposure, cur.highlights,
                cur.shadows, cur.temperature, cur.colorPreset, next, cur.captions));
    }

    public boolean addCaption(@NonNull String text, @NonNull String fontId, @NonNull String colorHex) {
        return addCaption(text, fontId, colorHex, null);
    }

    public boolean addCaption(
            @NonNull String text,
            @NonNull String fontId,
            @NonNull String colorHex,
            @Nullable String backgroundColorHex) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return false;
        EditState cur = current();
        if (cur.captions.size() >= MAX_CAPTIONS) {
            return false;
        }
        List<CaptionLayerDto> next = new ArrayList<>(cur.captions);
        next.add(new CaptionLayerDto(trimmed, fontId, colorHex, backgroundColorHex, 0.5, 0.80, 1.0, 0.0));
        pushState(new EditState(cur.crop, cur.rotationDegrees, cur.exposure, cur.highlights,
                cur.shadows, cur.temperature, cur.colorPreset, cur.stickers, next));
        return true;
    }

    public void updateCaptionTransform(int index, double nx, double ny, double scale, double rotationDeg) {
        EditState cur = current();
        if (index < 0 || index >= cur.captions.size()) return;
        List<CaptionLayerDto> next = new ArrayList<>(cur.captions);
        CaptionLayerDto old = next.get(index);
        next.set(index, new CaptionLayerDto(
                old.text, old.fontId, old.color, old.backgroundColor, nx, ny, scale, rotationDeg));
        pushState(new EditState(cur.crop, cur.rotationDegrees, cur.exposure, cur.highlights,
                cur.shadows, cur.temperature, cur.colorPreset, cur.stickers, next));
    }

    public void updateCaptionStyle(int index, @Nullable String fontId, @Nullable String colorHex) {
        updateCaptionStyle(index, fontId, colorHex, false, null);
    }

    public void updateCaptionStyle(
            int index,
            @Nullable String fontId,
            @Nullable String colorHex,
            boolean updateBackground,
            @Nullable String backgroundColorHex) {
        EditState cur = current();
        if (index < 0 || index >= cur.captions.size()) return;
        CaptionLayerDto old = cur.captions.get(index);
        String nextFont = (fontId != null && !fontId.trim().isEmpty()) ? fontId.trim() : old.fontId;
        String nextColor = (colorHex != null && !colorHex.trim().isEmpty()) ? colorHex.trim() : old.color;
        String nextBg;
        if (updateBackground) {
            nextBg = (backgroundColorHex != null && !backgroundColorHex.trim().isEmpty())
                    ? backgroundColorHex.trim() : null;
        } else if (colorHex != null && !colorHex.trim().isEmpty() && old.backgroundColor != null) {
            // Keep backdrop paired harmoniously when the user changes text color on a caption with backdrop enabled.
            nextBg = CaptionLayerDto.pairedBackgroundFor(nextColor);
        } else {
            nextBg = old.backgroundColor;
        }
        boolean sameBg = (nextBg == null && old.backgroundColor == null)
                || (nextBg != null && nextBg.equalsIgnoreCase(old.backgroundColor));
        if (nextFont.equals(old.fontId) && nextColor.equalsIgnoreCase(old.color) && sameBg) {
            return;
        }
        List<CaptionLayerDto> next = new ArrayList<>(cur.captions);
        next.set(index, new CaptionLayerDto(
                old.text, nextFont, nextColor, nextBg, old.x, old.y, old.scale, old.rotationDegrees));
        pushState(new EditState(cur.crop, cur.rotationDegrees, cur.exposure, cur.highlights,
                cur.shadows, cur.temperature, cur.colorPreset, cur.stickers, next));
    }

    public void removeLayer(boolean isSticker, int index) {
        EditState cur = current();
        if (isSticker) {
            if (index < 0 || index >= cur.stickers.size()) return;
            List<StickerLayerDto> next = new ArrayList<>(cur.stickers);
            next.remove(index);
            pushState(new EditState(cur.crop, cur.rotationDegrees, cur.exposure, cur.highlights,
                    cur.shadows, cur.temperature, cur.colorPreset, next, cur.captions));
        } else {
            if (index < 0 || index >= cur.captions.size()) return;
            List<CaptionLayerDto> next = new ArrayList<>(cur.captions);
            next.remove(index);
            pushState(new EditState(cur.crop, cur.rotationDegrees, cur.exposure, cur.highlights,
                    cur.shadows, cur.temperature, cur.colorPreset, cur.stickers, next));
        }
    }

    public void undo() {
        if (undoStack.isEmpty()) return;
        redoStack.push(current());
        EditState prev = undoStack.pop();
        editState.setValue(prev);
        invalidateActiveKey();
        updateHistoryFlags();
    }

    public void redo() {
        if (redoStack.isEmpty()) return;
        undoStack.push(current());
        EditState next = redoStack.pop();
        editState.setValue(next);
        invalidateActiveKey();
        updateHistoryFlags();
    }

    public void saveEdit() {
        if (saveState.getValue() == SaveState.SAVING || currentPhotoId.isEmpty()) {
            return;
        }
        EditState state = current();
        PhotoEditRequest request = state.toRequest();
        final String submittedPhotoId = currentPhotoId;
        if (activeIdempotencyKey == null) {
            activeIdempotencyKey = UUID.randomUUID().toString();
        }
        persistDraft(submittedPhotoId, request, activeIdempotencyKey);
        saveState.setValue(SaveState.SAVING);
        track(repository.submitEditAndPoll(
                submittedPhotoId,
                request,
                activeIdempotencyKey,
                new PhotoMediaRepository.AsyncPollCallback<>() {
                    @Override
                    public void onSubmitted(@NonNull String jobId) {
                        // L8 polling continues in background.
                    }

                    @Override
                    public void onReady(@NonNull PhotoDto result) {
                        persistSavedRecipe(submittedPhotoId, request);
                        clearDraft(submittedPhotoId);
                        activeIdempotencyKey = null;
                        savedPhoto.postValue(result);
                        saveState.postValue(SaveState.READY);
                    }

                    @Override
                    public void onError(@NonNull ApiError error) {
                        boolean retryable = error.networkError
                                || PhotoMediaRepository.CODE_POLL_TIMEOUT.equalsIgnoreCase(error.code);
                        if (!retryable) {
                            activeIdempotencyKey = null;
                            clearDraft(submittedPhotoId);
                        }
                        saveError.postValue(error);
                        saveState.postValue(SaveState.ERROR);
                    }
                }));
    }

    private void pushState(@NonNull EditState next) {
        undoStack.push(current());
        redoStack.clear();
        editState.setValue(next);
        invalidateActiveKey();
        updateHistoryFlags();
    }

    private void invalidateActiveKey() {
        activeIdempotencyKey = null;
        if (!currentPhotoId.isEmpty()) {
            draftPrefs.edit().remove("key_" + currentPhotoId).apply();
        }
    }

    @NonNull
    private EditState current() {
        EditState val = editState.getValue();
        return val == null ? EditState.initial() : val;
    }

    private void updateHistoryFlags() {
        canUndo.setValue(!undoStack.isEmpty());
        canRedo.setValue(!redoStack.isEmpty());
    }

    private void persistDraft(@NonNull String photoId, @NonNull PhotoEditRequest request, @NonNull String key) {
        draftPrefs.edit().putString("draft_" + photoId, GSON.toJson(request))
                .putString("key_" + photoId, key).apply();
    }

    private void clearDraft(@NonNull String photoId) {
        draftPrefs.edit().remove("draft_" + photoId).remove("key_" + photoId).apply();
    }

    private void persistSavedRecipe(@NonNull String photoId, @NonNull PhotoEditRequest request) {
        draftPrefs.edit().putString("saved_recipe_" + photoId, GSON.toJson(request)).apply();
    }

    /** Clears locally cached edit draft and last saved recipe when a photo is deleted. */
    public static void clearStoredRecipesForPhoto(@NonNull Context context, @NonNull String photoId) {
        context.getApplicationContext()
                .getSharedPreferences(DRAFT_PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove("draft_" + photoId)
                .remove("key_" + photoId)
                .remove("saved_recipe_" + photoId)
                .apply();
    }

    private void restoreDraftIfPresent(@NonNull String photoId) {
        // 1. Prefer an unsaved offline/timeout draft if present
        String rawDraft = draftPrefs.getString("draft_" + photoId, null);
        if (rawDraft != null && !rawDraft.trim().isEmpty()) {
            try {
                PhotoEditRequest restored = GSON.fromJson(rawDraft, PhotoEditRequest.class);
                if (restored != null) {
                    activeIdempotencyKey = draftPrefs.getString("key_" + photoId, null);
                    editState.setValue(EditState.fromRequest(restored));
                    draftRestoredEvent.setValue(true);
                    return;
                }
            } catch (Exception ignored) {
                clearDraft(photoId);
            }
        }
        // 2. Otherwise reload the last saved non-destructive edit recipe (Lightroom-style re-edit)
        String rawSaved = draftPrefs.getString("saved_recipe_" + photoId, null);
        if (rawSaved == null || rawSaved.trim().isEmpty()) {
            return;
        }
        try {
            PhotoEditRequest saved = GSON.fromJson(rawSaved, PhotoEditRequest.class);
            if (saved != null) {
                editState.setValue(EditState.fromRequest(saved));
            }
        } catch (Exception ignored) {
            draftPrefs.edit().remove("saved_recipe_" + photoId).apply();
        }
    }

    @NonNull
    private static EditPresetsDto defaultPresets(@NonNull Context context) {
        List<PresetEntryDto> colors = new ArrayList<>();
        colors.add(new PresetEntryDto(
                ImageFilterHelper.PRESET_HANOI_FILM,
                context.getString(R.string.photo_edit_preset_hanoi_film),
                null));
        colors.add(new PresetEntryDto(
                ImageFilterHelper.PRESET_SEPIA_1990,
                context.getString(R.string.photo_edit_preset_sepia_1990),
                null));
        colors.add(new PresetEntryDto(
                ImageFilterHelper.PRESET_FADED_POSTCARD,
                context.getString(R.string.photo_edit_preset_faded_postcard),
                null));

        List<PresetEntryDto> fonts = new ArrayList<>();
        fonts.add(new PresetEntryDto(
                "fnt_handwriting_brush", context.getString(R.string.photo_edit_font_brush), null));
        fonts.add(new PresetEntryDto(
                "fnt_handwriting_pen", context.getString(R.string.photo_edit_font_pen), null));
        fonts.add(new PresetEntryDto(
                "fnt_heritage_serif", context.getString(R.string.photo_edit_font_serif), null));
        fonts.add(new PresetEntryDto(
                "fnt_sans_clean", context.getString(R.string.photo_edit_font_sans), null));
        fonts.add(new PresetEntryDto(
                "fnt_postmark_mono", context.getString(R.string.photo_edit_font_mono), null));
        return new EditPresetsDto(colors, fonts);
    }

    private void track(@NonNull Future<?> future) {
        activeTasks.add(future);
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        for (Future<?> f : activeTasks) {
            f.cancel(true);
        }
        activeTasks.clear();
        repository.shutdown();
    }
}
