package vn.edu.usth.hanoilens.ui.journal;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.google.android.material.chip.Chip;
import com.google.android.material.slider.Slider;
import com.google.android.material.snackbar.Snackbar;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.CaptionLayerDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.CropDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.EditPresetsDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.PresetEntryDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.StickerEntryDto;
import vn.edu.usth.hanoilens.data.repository.PhotoMediaRepository;
import vn.edu.usth.hanoilens.data.repository.PhotoMediaRepository.ApiError;
import vn.edu.usth.hanoilens.databinding.FragmentPhotoEditBinding;
import vn.edu.usth.hanoilens.databinding.ItemEditPresetBinding;
import vn.edu.usth.hanoilens.databinding.ItemEditStickerBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.common.RateLimitFeedback;
import vn.edu.usth.hanoilens.util.ImageFilterHelper;
import vn.edu.usth.hanoilens.viewmodel.PhotoEditViewModel;
import vn.edu.usth.hanoilens.viewmodel.PhotoEditViewModel.EditState;
import vn.edu.usth.hanoilens.viewmodel.PhotoEditViewModel.SaveState;

/**
 * P35 Photo Editor screen (Task T56): crop/rotate, tone adjustments, nostalgic color presets,
 * heritage stickers (with locked landmark stamp state), handwriting captions, Undo/Redo, and
 * server-side non-destructive save ({@code POST /v1/photos/{photoId}/edits} + poll to {@code READY}).
 */
public class PhotoEditFragment extends BaseFragment<FragmentPhotoEditBinding> {

    public static final String ARG_PHOTO_ID = "photoId";
    public static final String ARG_PHOTO_URL = "photoUrl";
    public static final String ARG_DESTINATION_NAME = "destinationName";
    public static final String ARG_CAPTURED_AT = "capturedAt";

    private static final DateTimeFormatter DATE_STICKER_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT).withZone(ZoneId.systemDefault());

    private static final String STATE_ACTIVE_TAB = "state_active_tab";
    private static final String STATE_CROP_MODE = "state_crop_mode";
    private static final String STATE_SELECTED_FONT = "state_selected_font";
    private static final String STATE_SELECTED_COLOR = "state_selected_color";
    private static final String STATE_CAPTION_BG_ENABLED = "state_caption_bg_enabled";
    private static final String STATE_SELECTED_IS_STICKER = "state_selected_is_sticker";
    private static final String STATE_SELECTED_LAYER_INDEX = "state_selected_layer_index";

    private enum ToolTab {
        CROP, ADJUST, PRESETS, STICKERS, CAPTION
    }

    private enum CropPresetMode {
        FULL, CUSTOM, RATIO_1_1, RATIO_4_3, RATIO_3_4
    }

    private static final String[] CAPTION_COLORS = {
            "#FFF8F1", "#FFFFFF", "#1F1B17", "#A63A2A", "#D9A441", "#2D6A5C"
    };

    private PhotoEditViewModel viewModel;
    private String photoId = "";
    private String photoUrl;
    @Nullable
    private String capturedAtIso;
    private Bitmap loadedBitmap;
    private ToolTab activeTab = ToolTab.PRESETS;
    private CropPresetMode cropPresetMode = CropPresetMode.FULL;

    private boolean selectedIsSticker = false;
    private int selectedLayerIndex = -1;
    private String selectedFontId = "fnt_handwriting_brush";
    private String selectedColorHex = CAPTION_COLORS[0];
    private boolean captionBgEnabled = false;
    private boolean syncingSliders = false;

    private PresetStripAdapter presetAdapter;
    private StickerStripAdapter stickerAdapter;

    @Override
    protected FragmentPhotoEditBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentPhotoEditBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(PhotoEditViewModel.class);

        Bundle args = getArguments() == null ? new Bundle() : getArguments();
        photoId = args.getString(ARG_PHOTO_ID, "");
        photoUrl = args.getString(ARG_PHOTO_URL, null);
        capturedAtIso = args.getString(ARG_CAPTURED_AT, null);

        if (savedInstanceState != null) {
            int tabOrdinal = savedInstanceState.getInt(STATE_ACTIVE_TAB, ToolTab.PRESETS.ordinal());
            ToolTab[] tabs = ToolTab.values();
            activeTab = (tabOrdinal >= 0 && tabOrdinal < tabs.length) ? tabs[tabOrdinal] : ToolTab.PRESETS;
            int cropOrdinal = savedInstanceState.getInt(STATE_CROP_MODE, CropPresetMode.FULL.ordinal());
            CropPresetMode[] cropModes = CropPresetMode.values();
            cropPresetMode = (cropOrdinal >= 0 && cropOrdinal < cropModes.length)
                    ? cropModes[cropOrdinal] : CropPresetMode.FULL;
            selectedFontId = savedInstanceState.getString(STATE_SELECTED_FONT, selectedFontId);
            selectedColorHex = savedInstanceState.getString(STATE_SELECTED_COLOR, selectedColorHex);
            captionBgEnabled = savedInstanceState.getBoolean(STATE_CAPTION_BG_ENABLED, false);
            selectedIsSticker = savedInstanceState.getBoolean(STATE_SELECTED_IS_STICKER, false);
            selectedLayerIndex = savedInstanceState.getInt(STATE_SELECTED_LAYER_INDEX, -1);
        }

        applySystemBarInsets();
        setupCanvas();
        setupToolPanels();
        setupBottomTabs();
        bindTopBar();
        observeViewModel();

        selectToolTab(activeTab);

        viewModel.initIfNeeded(photoId);
        loadPhotoIntoCanvas();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_ACTIVE_TAB, activeTab.ordinal());
        outState.putInt(STATE_CROP_MODE, cropPresetMode.ordinal());
        outState.putString(STATE_SELECTED_FONT, selectedFontId);
        outState.putString(STATE_SELECTED_COLOR, selectedColorHex);
        outState.putBoolean(STATE_CAPTION_BG_ENABLED, captionBgEnabled);
        outState.putBoolean(STATE_SELECTED_IS_STICKER, selectedIsSticker);
        outState.putInt(STATE_SELECTED_LAYER_INDEX, selectedLayerIndex);
    }

    private void applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(getBinding().rootPhotoEdit, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(0, bars.top, 0, bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(getBinding().rootPhotoEdit);
    }

    private void bindTopBar() {
        getBinding().btnEditClose.setOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());
        getBinding().btnEditUndo.setOnClickListener(v -> viewModel.undo());
        getBinding().btnEditRedo.setOnClickListener(v -> viewModel.redo());
        getBinding().btnEditSave.setOnClickListener(v -> {
            EditState state = viewModel.getEditState().getValue();
            if (state == null || !state.hasAnyEdit()) {
                Snackbar.make(getBinding().rootPhotoEdit, R.string.photo_edit_no_changes, Snackbar.LENGTH_SHORT).show();
                return;
            }
            viewModel.saveEdit();
        });
    }

    private void setupCanvas() {
        getBinding().canvasPhotoEditor.setOnLayerTransformListener(new PhotoEditorCanvasView.OnLayerTransformListener() {
            @Override
            public void onLayerSelected(boolean isSticker, int index) {
                selectedIsSticker = isSticker;
                selectedLayerIndex = index;
                if (!isSticker && index >= 0) {
                    EditState cur = viewModel.getEditState().getValue();
                    if (cur != null && index < cur.captions.size()) {
                        CaptionLayerDto c = cur.captions.get(index);
                        selectedFontId = c.fontId;
                        selectedColorHex = c.color;
                        captionBgEnabled = c.backgroundColor != null && !c.backgroundColor.trim().isEmpty();
                        syncCaptionChipSelection();
                    }
                }
            }

            @Override
            public void onLayerRemoved(boolean isSticker, int index) {
                selectedLayerIndex = -1;
                viewModel.removeLayer(isSticker, index);
            }

            @Override
            public void onStickerTransformed(int index, double nx, double ny, double scale, double rotationDeg) {
                viewModel.updateStickerTransform(index, nx, ny, scale, rotationDeg);
            }

            @Override
            public void onCaptionTransformed(int index, double nx, double ny, double scale, double rotationDeg) {
                viewModel.updateCaptionTransform(index, nx, ny, scale, rotationDeg);
            }

            @Override
            public void onCropChanged(@Nullable CropDto crop, boolean enteredCustom) {
                if (crop == null) {
                    cropPresetMode = CropPresetMode.FULL;
                } else if (enteredCustom) {
                    cropPresetMode = CropPresetMode.CUSTOM;
                }
                applyCropChipUiFromMode();
                viewModel.setCrop(crop);
            }
        });
    }

    private void setupToolPanels() {
        // 1. Crop & Rotate (Full, Custom freeform, 1:1, 4:3, 3:4 + zoom/pan + 3x3 dashed grid)
        getBinding().chipCropFull.setOnClickListener(v -> {
            cropPresetMode = CropPresetMode.FULL;
            getBinding().canvasPhotoEditor.resetCropViewport();
            getBinding().canvasPhotoEditor.setCropAspectRatio(0f);
            viewModel.setCrop(null);
        });
        getBinding().chipCropCustom.setOnClickListener(v -> {
            cropPresetMode = CropPresetMode.CUSTOM;
            getBinding().canvasPhotoEditor.setCropAspectRatio(0f);
            EditState cur = viewModel.getEditState().getValue();
            if (cur == null || cur.crop == null) {
                viewModel.setCrop(new CropDto(0.08, 0.08, 0.84, 0.84));
            }
        });
        getBinding().chipCrop11.setOnClickListener(v -> {
            cropPresetMode = CropPresetMode.RATIO_1_1;
            getBinding().canvasPhotoEditor.resetCropViewport();
            getBinding().canvasPhotoEditor.setCropAspectRatio(1f);
            viewModel.setCrop(computeCenteredCrop(1f));
        });
        getBinding().chipCrop43.setOnClickListener(v -> {
            cropPresetMode = CropPresetMode.RATIO_4_3;
            getBinding().canvasPhotoEditor.resetCropViewport();
            getBinding().canvasPhotoEditor.setCropAspectRatio(4f / 3f);
            viewModel.setCrop(computeCenteredCrop(4f / 3f));
        });
        getBinding().chipCrop34.setOnClickListener(v -> {
            cropPresetMode = CropPresetMode.RATIO_3_4;
            getBinding().canvasPhotoEditor.resetCropViewport();
            getBinding().canvasPhotoEditor.setCropAspectRatio(3f / 4f);
            viewModel.setCrop(computeCenteredCrop(3f / 4f));
        });
        getBinding().btnRotateLeft.setOnClickListener(v -> handleRotate(-90f));
        getBinding().btnRotateRight.setOnClickListener(v -> handleRotate(90f));
        getBinding().btnCropReset.setOnClickListener(v -> {
            cropPresetMode = CropPresetMode.FULL;
            getBinding().canvasPhotoEditor.resetCropViewport();
            getBinding().chipCropFull.setChecked(true);
            viewModel.resetCropAndRotation();
        });

        // 2. Tone adjustment sliders + Reset button
        Slider.OnSliderTouchListener sliderTouchCommit = new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider slider) {
            }

            @Override
            public void onStopTrackingTouch(@NonNull Slider slider) {
                if (!syncingSliders) {
                    viewModel.setAdjustments(
                            getBinding().sliderExposure.getValue(),
                            getBinding().sliderHighlights.getValue(),
                            getBinding().sliderShadows.getValue(),
                            getBinding().sliderTemperature.getValue());
                }
            }
        };
        Slider.OnChangeListener livePreviewChange = (slider, value, fromUser) -> {
            if (fromUser && !syncingSliders) {
                EditState cur = viewModel.getEditState().getValue();
                if (cur != null) {
                    getBinding().canvasPhotoEditor.updateState(
                            cur.colorPreset,
                            getBinding().sliderExposure.getValue(),
                            getBinding().sliderHighlights.getValue(),
                            getBinding().sliderShadows.getValue(),
                            getBinding().sliderTemperature.getValue(),
                            cur.rotationDegrees,
                            cur.crop,
                            cur.stickers,
                            cur.captions,
                            selectedIsSticker,
                            selectedLayerIndex);
                }
            }
        };
        for (Slider s : new Slider[]{
                getBinding().sliderExposure,
                getBinding().sliderHighlights,
                getBinding().sliderShadows,
                getBinding().sliderTemperature}) {
            s.addOnSliderTouchListener(sliderTouchCommit);
            s.addOnChangeListener(livePreviewChange);
        }
        getBinding().btnAdjustReset.setOnClickListener(v -> viewModel.resetAdjustments());

        // 3. Nostalgic Presets RecyclerView
        presetAdapter = new PresetStripAdapter(presetId -> viewModel.setColorPreset(presetId));
        getBinding().rvEditPresets.setLayoutManager(
                new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        getBinding().rvEditPresets.setAdapter(presetAdapter);

        // 4. Stickers RecyclerView (Date auto-fills photo/today date; generic TEXT sticker hidden)
        stickerAdapter = new StickerStripAdapter(entry -> {
            if (!entry.isAvailable()) {
                Snackbar.make(getBinding().rootPhotoEdit, R.string.photo_edit_sticker_locked, Snackbar.LENGTH_LONG)
                        .show();
                return;
            }
            if ("DATE".equalsIgnoreCase(entry.getType()) || "stk_date".equals(entry.getId())) {
                addStickerLayer(entry, resolveDateStickerText());
            } else {
                addStickerLayer(entry, null);
            }
        });
        getBinding().rvEditStickers.setLayoutManager(
                new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        getBinding().rvEditStickers.setAdapter(stickerAdapter);

        // 5. Captions panel
        getBinding().btnAddCaption.setOnClickListener(v -> {
            CharSequence raw = getBinding().etCaptionText.getText();
            String text = raw == null ? "" : raw.toString().trim();
            if (text.isEmpty()) return;
            String bgHex = captionBgEnabled ? CaptionLayerDto.pairedBackgroundFor(selectedColorHex) : null;
            if (viewModel.addCaption(text, selectedFontId, selectedColorHex, bgHex)) {
                getBinding().etCaptionText.setText("");
                EditState updated = viewModel.getEditState().getValue();
                if (updated != null && !updated.captions.isEmpty()) {
                    selectedIsSticker = false;
                    selectedLayerIndex = updated.captions.size() - 1;
                    pushStateToCanvas(updated);
                }
            }
        });
        getBinding().chipCaptionBgToggle.setChecked(captionBgEnabled);
        getBinding().chipCaptionBgToggle.setOnClickListener(v -> {
            captionBgEnabled = getBinding().chipCaptionBgToggle.isChecked();
            String bgHex = captionBgEnabled ? CaptionLayerDto.pairedBackgroundFor(selectedColorHex) : null;
            if (!selectedIsSticker && selectedLayerIndex >= 0) {
                viewModel.updateCaptionStyle(selectedLayerIndex, null, null, true, bgHex);
            }
        });
        populateCaptionColors();
    }

    @NonNull
    private String resolveDateStickerText() {
        if (capturedAtIso != null && !capturedAtIso.trim().isEmpty()) {
            try {
                return DATE_STICKER_FORMAT.format(Instant.parse(capturedAtIso.trim()));
            } catch (Exception ignored) {
                // Fall back to today's date
            }
        }
        return DATE_STICKER_FORMAT.format(Instant.now());
    }

    private void addStickerLayer(@NonNull StickerEntryDto entry, @Nullable String customText) {
        String cleanText = (customText == null || customText.trim().isEmpty()) ? null : customText.trim();
        if (viewModel.addSticker(entry, cleanText)) {
            EditState updated = viewModel.getEditState().getValue();
            if (updated != null && !updated.stickers.isEmpty()) {
                selectedIsSticker = true;
                selectedLayerIndex = updated.stickers.size() - 1;
                pushStateToCanvas(updated);
            }
        }
    }

    private void pushStateToCanvas(@NonNull EditState state) {
        if (getView() == null) return;
        getBinding().canvasPhotoEditor.updateState(
                state.colorPreset,
                state.exposure,
                state.highlights,
                state.shadows,
                state.temperature,
                state.rotationDegrees,
                state.crop,
                state.stickers,
                state.captions,
                selectedIsSticker,
                selectedLayerIndex);
    }

    private void populateCaptionColors() {
        int[] labelRes = {
                R.string.photo_edit_color_cream,
                R.string.photo_edit_color_white,
                R.string.photo_edit_color_black,
                R.string.photo_edit_color_red,
                R.string.photo_edit_color_gold,
                R.string.photo_edit_color_green
        };
        int swatchPx = Math.round(14 * getResources().getDisplayMetrics().density);
        getBinding().chipsCaptionColors.removeAllViews();
        for (int i = 0; i < CAPTION_COLORS.length; i++) {
            final String hex = CAPTION_COLORS[i];
            Chip chip = new Chip(requireContext());
            chip.setText(getString(labelRes[i]));
            chip.setTag(hex);
            chip.setCheckable(true);
            chip.setChecked(hex.equalsIgnoreCase(selectedColorHex));

            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setSize(swatchPx, swatchPx);
            dot.setColor(Color.parseColor(hex));
            dot.setStroke(Math.max(1, Math.round(getResources().getDisplayMetrics().density)),
                    Color.argb(110, 0, 0, 0));
            chip.setChipIcon(dot);
            chip.setChipIconVisible(true);

            chip.setOnClickListener(v -> {
                selectedColorHex = hex;
                if (!selectedIsSticker && selectedLayerIndex >= 0) {
                    String bgHex = captionBgEnabled ? CaptionLayerDto.pairedBackgroundFor(hex) : null;
                    viewModel.updateCaptionStyle(selectedLayerIndex, null, hex, true, bgHex);
                }
            });
            getBinding().chipsCaptionColors.addView(chip);
        }
    }

    private void populateCaptionFonts(@NonNull List<PresetEntryDto> fonts) {
        getBinding().chipsCaptionFonts.removeAllViews();
        for (int i = 0; i < fonts.size(); i++) {
            PresetEntryDto font = fonts.get(i);
            Chip chip = new Chip(requireContext());
            chip.setText(font.getName());
            chip.setTag(font.getId());
            chip.setTypeface(PhotoEditorCanvasView.resolveFontTypeface(requireContext(), font.getId()));
            chip.setCheckable(true);
            boolean isSelected = font.getId().equals(selectedFontId) || (i == 0 && selectedFontId.isEmpty());
            chip.setChecked(isSelected);
            if (isSelected) {
                selectedFontId = font.getId();
            }
            chip.setOnClickListener(v -> {
                selectedFontId = font.getId();
                if (!selectedIsSticker && selectedLayerIndex >= 0) {
                    viewModel.updateCaptionStyle(selectedLayerIndex, font.getId(), null);
                }
            });
            getBinding().chipsCaptionFonts.addView(chip);
        }
    }

    private void syncCaptionChipSelection() {
        if (getView() == null) return;
        getBinding().chipCaptionBgToggle.setChecked(captionBgEnabled);
        for (int i = 0; i < getBinding().chipsCaptionFonts.getChildCount(); i++) {
            View child = getBinding().chipsCaptionFonts.getChildAt(i);
            if (child instanceof Chip && selectedFontId.equals(child.getTag())) {
                ((Chip) child).setChecked(true);
                break;
            }
        }
        for (int i = 0; i < getBinding().chipsCaptionColors.getChildCount(); i++) {
            View child = getBinding().chipsCaptionColors.getChildAt(i);
            if (child instanceof Chip && child.getTag() instanceof String
                    && selectedColorHex.equalsIgnoreCase((String) child.getTag())) {
                ((Chip) child).setChecked(true);
                break;
            }
        }
    }

    private void setupBottomTabs() {
        getBinding().tabEditCrop.setOnClickListener(v -> selectToolTab(ToolTab.CROP));
        getBinding().tabEditAdjust.setOnClickListener(v -> selectToolTab(ToolTab.ADJUST));
        getBinding().tabEditPresets.setOnClickListener(v -> selectToolTab(ToolTab.PRESETS));
        getBinding().tabEditStickers.setOnClickListener(v -> selectToolTab(ToolTab.STICKERS));
        getBinding().tabEditCaption.setOnClickListener(v -> selectToolTab(ToolTab.CAPTION));
    }

    private void selectToolTab(@NonNull ToolTab tab) {
        activeTab = tab;
        getBinding().canvasPhotoEditor.setCropMode(tab == ToolTab.CROP);
        getBinding().panelEditCrop.setVisibility(tab == ToolTab.CROP ? View.VISIBLE : View.GONE);
        getBinding().panelEditAdjust.setVisibility(tab == ToolTab.ADJUST ? View.VISIBLE : View.GONE);
        getBinding().rvEditPresets.setVisibility(tab == ToolTab.PRESETS ? View.VISIBLE : View.GONE);
        getBinding().panelEditStickers.setVisibility(tab == ToolTab.STICKERS ? View.VISIBLE : View.GONE);
        getBinding().panelEditCaption.setVisibility(tab == ToolTab.CAPTION ? View.VISIBLE : View.GONE);

        styleToolTab(getBinding().ivTabCrop, getBinding().tvTabCrop, tab == ToolTab.CROP);
        styleToolTab(getBinding().ivTabAdjust, getBinding().tvTabAdjust, tab == ToolTab.ADJUST);
        styleToolTab(getBinding().ivTabPresets, getBinding().tvTabPresets, tab == ToolTab.PRESETS);
        styleToolTab(getBinding().ivTabStickers, getBinding().tvTabStickers, tab == ToolTab.STICKERS);
        styleToolTab(getBinding().ivTabCaption, getBinding().tvTabCaption, tab == ToolTab.CAPTION);
    }

    private void styleToolTab(@NonNull ImageView icon, @NonNull TextView label, boolean active) {
        if (active) {
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(999f);
            pill.setColor(ContextCompat.getColor(requireContext(), R.color.primary_container));
            icon.setBackground(pill);
            icon.setColorFilter(ContextCompat.getColor(requireContext(), R.color.on_primary_container));
            label.setTextColor(ContextCompat.getColor(requireContext(), R.color.primary));
        } else {
            icon.setBackground(null);
            icon.setColorFilter(ContextCompat.getColor(requireContext(), R.color.on_surface_variant));
            label.setTextColor(ContextCompat.getColor(requireContext(), R.color.on_surface_variant));
        }
    }

    private void observeViewModel() {
        viewModel.getEditState().observe(getViewLifecycleOwner(), state -> {
            if (getView() == null || state == null) return;
            syncingSliders = true;
            getBinding().sliderExposure.setValue(state.exposure);
            getBinding().sliderHighlights.setValue(state.highlights);
            getBinding().sliderShadows.setValue(state.shadows);
            getBinding().sliderTemperature.setValue(state.temperature);
            syncingSliders = false;

            if (selectedIsSticker && selectedLayerIndex >= state.stickers.size()) {
                selectedLayerIndex = -1;
            } else if (!selectedIsSticker && selectedLayerIndex >= state.captions.size()) {
                selectedLayerIndex = -1;
            }

            presetAdapter.setSelectedPresetId(state.colorPreset);
            syncCropChipSelection(state);
            pushStateToCanvas(state);
        });

        viewModel.getCanUndo().observe(getViewLifecycleOwner(), enabled -> {
            if (getView() == null) return;
            boolean ok = Boolean.TRUE.equals(enabled);
            getBinding().btnEditUndo.setEnabled(ok);
            getBinding().btnEditUndo.setAlpha(ok ? 1f : 0.35f);
        });

        viewModel.getCanRedo().observe(getViewLifecycleOwner(), enabled -> {
            if (getView() == null) return;
            boolean ok = Boolean.TRUE.equals(enabled);
            getBinding().btnEditRedo.setEnabled(ok);
            getBinding().btnEditRedo.setAlpha(ok ? 1f : 0.35f);
        });

        viewModel.getPresetsCatalogue().observe(getViewLifecycleOwner(), presets -> {
            if (getView() == null || presets == null) return;
            presetAdapter.submitPresets(presets.getColorPresets(), loadedBitmap);
            populateCaptionFonts(presets.getCaptionFonts());
        });

        viewModel.getStickersCatalogue().observe(getViewLifecycleOwner(), stickers -> {
            if (getView() == null || stickers == null) return;
            // Filter out generic TEXT ("Sticker") placeholder per UX feedback
            List<StickerEntryDto> filtered = new ArrayList<>();
            for (StickerEntryDto entry : stickers) {
                if ("TEXT".equalsIgnoreCase(entry.getType()) || "stk_text_hanoi_heart".equals(entry.getId())) {
                    continue;
                }
                filtered.add(entry);
            }
            stickerAdapter.submitStickers(filtered);
            prefetchStickerBitmaps(filtered);
        });

        viewModel.getDraftRestoredEvent().observe(getViewLifecycleOwner(), restored -> {
            if (Boolean.TRUE.equals(restored) && getView() != null) {
                viewModel.consumeDraftRestoredEvent();
                Snackbar.make(getBinding().rootPhotoEdit, R.string.photo_edit_draft_restored, Snackbar.LENGTH_SHORT)
                        .show();
            }
        });

        viewModel.getSaveState().observe(getViewLifecycleOwner(), state -> {
            if (getView() == null || state == null) return;
            boolean saving = state == SaveState.SAVING;
            getBinding().btnEditSave.setEnabled(!saving);
            getBinding().overlayEditSaving.setVisibility(saving ? View.VISIBLE : View.GONE);
            if (state == SaveState.READY && viewModel.getSavedPhoto().getValue() != null && isAdded()) {
                viewModel.consumeSavedPhoto();
                Toast.makeText(requireContext(), R.string.photo_edit_saved_toast, Toast.LENGTH_SHORT).show();
                Bundle result = new Bundle();
                result.putString(PhotoViewerFragment.RESULT_EXTRA_PHOTO_ID, photoId);
                getParentFragmentManager().setFragmentResult(PhotoViewerFragment.RESULT_KEY_PHOTO_EDITED, result);
                NavHostFragment.findNavController(this).popBackStack();
            }
        });

        viewModel.getSaveError().observe(getViewLifecycleOwner(), error -> {
            if (error == null || getView() == null) return;
            viewModel.consumeSaveError();
            handleSaveError(error);
        });
    }

    private void handleSaveError(@NonNull ApiError error) {
        if (error.httpCode == 429) {
            RateLimitFeedback.showRateLimitedSnackbar(getBinding().rootPhotoEdit, error.retryAfterSeconds);
            return;
        }
        if (error.networkError) {
            Snackbar.make(getBinding().rootPhotoEdit, R.string.photo_edit_error_offline, Snackbar.LENGTH_LONG).show();
            return;
        }
        if (PhotoMediaRepository.CODE_POLL_TIMEOUT.equalsIgnoreCase(error.code)) {
            Snackbar.make(getBinding().rootPhotoEdit, R.string.photo_edit_error_timeout, Snackbar.LENGTH_LONG).show();
            return;
        }
        if (PhotoMediaRepository.CODE_STICKER_NOT_AVAILABLE.equalsIgnoreCase(error.code)) {
            Snackbar.make(getBinding().rootPhotoEdit, R.string.photo_edit_sticker_not_available, Snackbar.LENGTH_LONG)
                    .show();
            return;
        }
        if (PhotoMediaRepository.CODE_VALIDATION_ERROR.equalsIgnoreCase(error.code) || error.httpCode == 422) {
            Snackbar.make(getBinding().rootPhotoEdit, R.string.photo_edit_error_validation, Snackbar.LENGTH_LONG)
                    .show();
            return;
        }
        Snackbar.make(getBinding().rootPhotoEdit, R.string.photo_edit_error_failed, Snackbar.LENGTH_LONG).show();
    }

    private void loadPhotoIntoCanvas() {
        if (photoUrl == null || photoUrl.trim().isEmpty()) {
            return;
        }
        // Downsample to <= 1600px on longest edge to avoid OOM while editing
        Glide.with(this)
                .asBitmap()
                .load(photoUrl)
                .override(1600, 1600)
                .into(new CustomTarget<Bitmap>() {
                    @Override
                    public void onResourceReady(@NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                        if (getView() == null) return;
                        loadedBitmap = resource;
                        getBinding().canvasPhotoEditor.setBitmap(resource);
                        EditPresetsDto presets = viewModel.getPresetsCatalogue().getValue();
                        if (presets != null) {
                            presetAdapter.submitPresets(presets.getColorPresets(), resource);
                        }
                        EditState cur = viewModel.getEditState().getValue();
                        if (cur != null) {
                            syncCropChipSelection(cur);
                        }
                    }

                    @Override
                    public void onLoadCleared(@Nullable Drawable placeholder) {
                    }
                });
    }

    private void prefetchStickerBitmaps(@NonNull List<StickerEntryDto> stickers) {
        if (!isAdded()) return;
        for (StickerEntryDto entry : stickers) {
            if (!entry.isAvailable() || entry.getImageUrl() == null || entry.getImageUrl().trim().isEmpty()) {
                continue;
            }
            Glide.with(this)
                    .asBitmap()
                    .load(entry.getImageUrl())
                    .override(256, 256)
                    .into(new CustomTarget<Bitmap>() {
                        @Override
                        public void onResourceReady(
                                @NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                            if (getView() != null) {
                                getBinding().canvasPhotoEditor.putStickerBitmap(entry.getId(), resource);
                            }
                        }

                        @Override
                        public void onLoadCleared(@Nullable Drawable placeholder) {
                        }
                    });
        }
    }

    private void syncCropChipSelection(@NonNull EditState state) {
        if (getView() == null) return;
        if (state.crop == null) {
            cropPresetMode = CropPresetMode.FULL;
        } else if (cropPresetMode == CropPresetMode.FULL) {
            // Restored crop (e.g., from draft or Undo) defaults to freeform Custom without auto-locking a ratio
            cropPresetMode = CropPresetMode.CUSTOM;
        }
        applyCropChipUiFromMode();
    }

    private void applyCropChipUiFromMode() {
        if (getView() == null) return;
        switch (cropPresetMode) {
            case FULL:
                getBinding().chipCropFull.setChecked(true);
                getBinding().canvasPhotoEditor.setCropAspectRatio(0f);
                break;
            case RATIO_1_1:
                getBinding().chipCrop11.setChecked(true);
                getBinding().canvasPhotoEditor.setCropAspectRatio(1f);
                break;
            case RATIO_4_3:
                getBinding().chipCrop43.setChecked(true);
                getBinding().canvasPhotoEditor.setCropAspectRatio(4f / 3f);
                break;
            case RATIO_3_4:
                getBinding().chipCrop34.setChecked(true);
                getBinding().canvasPhotoEditor.setCropAspectRatio(3f / 4f);
                break;
            case CUSTOM:
            default:
                getBinding().chipCropCustom.setChecked(true);
                getBinding().canvasPhotoEditor.setCropAspectRatio(0f);
                break;
        }
    }

    private void handleRotate(float deltaDegrees) {
        EditState cur = viewModel.getEditState().getValue();
        float currentRot = cur == null ? 0f : cur.rotationDegrees;
        float nextRot = PhotoEditViewModel.normalizeRotation(currentRot + deltaDegrees);
        float lockedAspect = lockedAspectForCurrentMode();
        if (lockedAspect > 0f) {
            CropDto updated = computeCenteredCropForRotation(lockedAspect, nextRot);
            viewModel.rotateByWithCrop(deltaDegrees, updated);
        } else {
            viewModel.rotateBy(deltaDegrees);
        }
    }

    private float lockedAspectForCurrentMode() {
        switch (cropPresetMode) {
            case RATIO_1_1:
                return 1f;
            case RATIO_4_3:
                return 4f / 3f;
            case RATIO_3_4:
                return 3f / 4f;
            default:
                return 0f;
        }
    }

    @NonNull
    private CropDto computeCenteredCrop(float targetAspect) {
        EditState cur = viewModel.getEditState().getValue();
        float rot = cur == null ? 0f : cur.rotationDegrees;
        return computeCenteredCropForRotation(targetAspect, rot);
    }

    @NonNull
    private CropDto computeCenteredCropForRotation(float targetAspect, float rotationDegrees) {
        if (loadedBitmap == null || loadedBitmap.getWidth() <= 0 || loadedBitmap.getHeight() <= 0) {
            return new CropDto(0.1, 0.1, 0.8, 0.8);
        }
        return PhotoEditViewModel.computeCenteredCrop(
                loadedBitmap.getWidth(), loadedBitmap.getHeight(), rotationDegrees, targetAspect);
    }

    // ---- Preset Strip Adapter ----

    private final class PresetStripAdapter extends RecyclerView.Adapter<PresetStripAdapter.PresetHolder> {
        interface OnPresetClick {
            void onClick(@NonNull String presetId);
        }

        private final List<PresetEntryDto> items = new ArrayList<>();
        private final Map<String, Bitmap> thumbCache = new HashMap<>();
        private final OnPresetClick onClick;
        private Bitmap baseBitmap;
        private String selectedPresetId = "";

        PresetStripAdapter(@NonNull OnPresetClick onClick) {
            this.onClick = onClick;
        }

        void submitPresets(@NonNull List<PresetEntryDto> serverPresets, @Nullable Bitmap sourceBitmap) {
            if (this.baseBitmap != sourceBitmap) {
                thumbCache.clear();
                this.baseBitmap = sourceBitmap;
            }
            items.clear();
            items.add(new PresetEntryDto(
                    ImageFilterHelper.PRESET_NONE,
                    getString(R.string.photo_edit_preset_original),
                    null));
            items.addAll(serverPresets);
            notifyDataSetChanged();
        }

        void setSelectedPresetId(@NonNull String presetId) {
            if (this.selectedPresetId.equals(presetId)) {
                return;
            }
            this.selectedPresetId = presetId;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public PresetHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new PresetHolder(ItemEditPresetBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull PresetHolder holder, int position) {
            PresetEntryDto entry = items.get(position);
            boolean selected = entry.getId().equals(selectedPresetId);
            holder.binding.tvPresetName.setText(entry.getName());
            holder.binding.tvPresetName.setTextColor(ContextCompat.getColor(
                    requireContext(), selected ? R.color.primary : R.color.on_surface));
            holder.binding.cardPresetThumb.setStrokeColor(ContextCompat.getColor(
                    requireContext(), selected ? R.color.primary : R.color.outline_variant));
            holder.binding.cardPresetThumb.setStrokeWidth(selected ? 6 : 2);

            if (baseBitmap != null) {
                Bitmap cached = thumbCache.get(entry.getId());
                if (cached == null) {
                    cached = ImageFilterHelper.renderPresetThumbnail(baseBitmap, entry.getId(), 136);
                    thumbCache.put(entry.getId(), cached);
                }
                holder.binding.ivPresetThumb.setImageBitmap(cached);
            } else if (entry.getPreviewUrl() != null) {
                Glide.with(holder.binding.ivPresetThumb).load(entry.getPreviewUrl()).centerCrop()
                        .into(holder.binding.ivPresetThumb);
            }
            holder.itemView.setOnClickListener(v -> onClick.onClick(entry.getId()));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class PresetHolder extends RecyclerView.ViewHolder {
            final ItemEditPresetBinding binding;

            PresetHolder(@NonNull ItemEditPresetBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }

    // ---- Sticker Strip Adapter ----

    private final class StickerStripAdapter extends RecyclerView.Adapter<StickerStripAdapter.StickerHolder> {
        interface OnStickerClick {
            void onClick(@NonNull StickerEntryDto entry);
        }

        private final List<StickerEntryDto> items = new ArrayList<>();
        private final OnStickerClick onClick;

        StickerStripAdapter(@NonNull OnStickerClick onClick) {
            this.onClick = onClick;
        }

        void submitStickers(@NonNull List<StickerEntryDto> list) {
            items.clear();
            items.addAll(list);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public StickerHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new StickerHolder(ItemEditStickerBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull StickerHolder holder, int position) {
            StickerEntryDto entry = items.get(position);
            holder.binding.tvStickerLabel.setText(friendlyStickerLabel(entry));
            holder.binding.overlayStickerLocked.setVisibility(entry.isAvailable() ? View.GONE : View.VISIBLE);

            if (entry.getImageUrl() != null && !entry.getImageUrl().trim().isEmpty()) {
                Glide.with(holder.binding.ivStickerThumb)
                        .load(entry.getImageUrl())
                        .placeholder(R.drawable.illus_postmark_hanoi)
                        .error(R.drawable.illus_postmark_hanoi)
                        .into(holder.binding.ivStickerThumb);
            } else {
                holder.binding.ivStickerThumb.setImageResource(R.drawable.illus_postmark_hanoi);
            }
            holder.itemView.setOnClickListener(v -> onClick.onClick(entry));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        @NonNull
        private String friendlyStickerLabel(@NonNull StickerEntryDto entry) {
            if ("STAMP".equalsIgnoreCase(entry.getType())) {
                return getString(R.string.photo_edit_sticker_type_stamp);
            }
            if ("POSTMARK".equalsIgnoreCase(entry.getType())) {
                return getString(R.string.photo_edit_sticker_type_postmark);
            }
            if ("DATE".equalsIgnoreCase(entry.getType())) {
                return getString(R.string.photo_edit_sticker_type_date);
            }
            if ("HEART".equalsIgnoreCase(entry.getType())) {
                return getString(R.string.photo_edit_sticker_type_heart);
            }
            if ("BADGE".equalsIgnoreCase(entry.getType())) {
                return getString(R.string.photo_edit_sticker_type_badge);
            }
            return getString(R.string.photo_edit_sticker_type_default);
        }

        final class StickerHolder extends RecyclerView.ViewHolder {
            final ItemEditStickerBinding binding;

            StickerHolder(@NonNull ItemEditStickerBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
