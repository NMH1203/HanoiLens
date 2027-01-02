package vn.edu.usth.hanoilens.ui.ai;

import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavBackStackEntry;
import androidx.navigation.NavController;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;
import com.bumptech.glide.Glide;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.LandmarkDetailDto;
import vn.edu.usth.hanoilens.databinding.FragmentLandmarkInfoBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.explore.HeritageExploreFragment;
import vn.edu.usth.hanoilens.util.LandmarkKnowledgeCatalog;
import vn.edu.usth.hanoilens.util.LandmarkPhotoResolver;
import vn.edu.usth.hanoilens.util.StampArtworkResolver;
import vn.edu.usth.hanoilens.viewmodel.LandmarkRecognitionViewModel;

/**
 * P24 Landmark / Architecture Info screen (Figma v3 2335:2098):
 * full-bleed hero photo, category + unlocked pills, compact landmark stamp card, 3 quick facts,
 * concise overview, architectural highlights card, quote callout, and fixed "Hỏi AI" action bar.
 */
public class LandmarkInfoFragment extends BaseFragment<FragmentLandmarkInfoBinding> {

    public static final String ARG_LANDMARK_ID = "landmarkId";
    public static final String ARG_DESTINATION_ID = "destinationId";
    public static final String ARG_DESTINATION_NAME = "destinationName";
    public static final String ARG_CONFIDENCE = "confidence";
    public static final String ARG_JUST_UNLOCKED = "justUnlocked";
    public static final String ARG_PHOTO_URI = "photoUri";

    private LandmarkRecognitionViewModel viewModel;
    private String landmarkId = "";
    private String destinationId = "";
    private String destinationName = "";
    private String landmarkName = "";
    private float confidence = -1f;
    private boolean justUnlocked;
    private String photoUri;

    @Override
    protected FragmentLandmarkInfoBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentLandmarkInfoBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(LandmarkRecognitionViewModel.class);

        Bundle args = getArguments() == null ? new Bundle() : getArguments();
        landmarkId = args.getString(ARG_LANDMARK_ID, "");
        destinationId = args.getString(ARG_DESTINATION_ID, "");
        destinationName = args.getString(ARG_DESTINATION_NAME, "");
        confidence = args.getFloat(ARG_CONFIDENCE, -1f);
        justUnlocked = args.getBoolean(ARG_JUST_UNLOCKED, false);
        photoUri = args.getString(ARG_PHOTO_URI, null);

        getBinding().includeLandmarkTopBar.getRoot().setTitle(R.string.ai_landmark_info_title);
        getBinding().includeLandmarkTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        if (confidence >= 0f) {
            getBinding().tvLandmarkConfidence.setText(viewModel.formatConfidenceLabel(confidence));
            getBinding().tvLandmarkConfidence.setVisibility(View.VISIBLE);
        } else {
            getBinding().tvLandmarkConfidence.setVisibility(View.GONE);
        }

        getBinding().tvStampStatus.setText(R.string.ai_landmark_stamp_collected);
        getBinding().tvStampNewBadge.setVisibility(justUnlocked ? View.VISIBLE : View.GONE);
        bindHeritageCrumbAndStampSubtitle();
        bindStampArtwork();
        bindHeroPhoto(null);
        bindCuratedProfile(LandmarkKnowledgeCatalog.findById(landmarkId), null);

        getBinding().btnLandmarkAskAi.setOnClickListener(v -> openFocusedAiChat());

        observeViewModel();
        if (!landmarkId.isEmpty()) {
            viewModel.loadLandmarkInfo(landmarkId);
        }
    }

    private void observeViewModel() {
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading -> {
            if (getView() == null) return;
            getBinding().progressLandmarkInfo.setVisibility(
                    Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE);
        });

        viewModel.getLandmarkDetail().observe(getViewLifecycleOwner(), this::bindDetail);

        viewModel.getLandmarkNotFound().observe(getViewLifecycleOwner(), notFound -> {
            if (getView() == null || !Boolean.TRUE.equals(notFound)) return;
            getBinding().cardLandmarkError.setVisibility(View.VISIBLE);
            getBinding().tvLandmarkError.setText(R.string.ai_landmark_not_found);
            getBinding().btnLandmarkAskAi.setEnabled(false);
        });

        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), err -> {
            if (getView() == null) return;
            if (err == null || err.isEmpty()) {
                getBinding().cardLandmarkError.setVisibility(View.GONE);
            } else {
                getBinding().cardLandmarkError.setVisibility(View.VISIBLE);
                getBinding().tvLandmarkError.setText(err);
            }
        });
    }

    private void bindDetail(@Nullable LandmarkDetailDto detail) {
        if (detail == null || getView() == null) return;

        landmarkName = detail.getName() == null ? "" : detail.getName();
        if (detail.getDestinationId() != null && destinationId.isEmpty()) {
            destinationId = detail.getDestinationId();
        }
        getBinding().includeLandmarkTopBar.getRoot().setTitle(landmarkName);
        getBinding().tvLandmarkName.setText(landmarkName);

        bindHeritageCrumbAndStampSubtitle();
        bindStampArtwork();
        bindHeroPhoto(detail.getImageUrl());
        bindCuratedProfile(LandmarkKnowledgeCatalog.findById(landmarkId), detail);
    }

    private void bindHeritageCrumbAndStampSubtitle() {
        if (destinationName != null && !destinationName.trim().isEmpty()) {
            getBinding().tvLandmarkHeritageCrumb.setText("· " + destinationName.trim());
            getBinding().tvLandmarkHeritageCrumb.setVisibility(View.VISIBLE);
            getBinding().tvStampSubtitle.setText(
                    getString(R.string.ai_landmark_stamp_subtitle_heritage, destinationName.trim()));
        } else {
            getBinding().tvLandmarkHeritageCrumb.setVisibility(View.GONE);
            getBinding().tvStampSubtitle.setText(R.string.ai_landmark_stamp_subtitle);
        }
    }

    private void bindStampArtwork() {
        String stampUrl = StampArtworkResolver.resolve(null, destinationId, landmarkId, landmarkName);
        if (stampUrl != null && !stampUrl.isEmpty()) {
            Glide.with(getBinding().ivLandmarkStamp)
                    .load(stampUrl)
                    .placeholder(R.drawable.illus_stamp_long_bien)
                    .error(R.drawable.illus_stamp_long_bien)
                    .into(getBinding().ivLandmarkStamp);
        } else {
            getBinding().ivLandmarkStamp.setImageResource(R.drawable.illus_stamp_long_bien);
        }
    }

    private void bindHeroPhoto(@Nullable String remoteImageUrl) {
        String bundled = LandmarkPhotoResolver.forLandmark(landmarkId, landmarkName);
        String chosen = bundled != null ? bundled
                : (photoUri != null && !photoUri.isEmpty() ? photoUri : remoteImageUrl);
        if (chosen != null && !chosen.isEmpty()) {
            Glide.with(getBinding().ivLandmarkHero)
                    .load(chosen)
                    .placeholder(R.drawable.bg_cover_placeholder)
                    .centerCrop()
                    .into(getBinding().ivLandmarkHero);
        }
    }

    private void bindCuratedProfile(
            @Nullable LandmarkKnowledgeCatalog.Profile profile,
            @Nullable LandmarkDetailDto detail) {
        if (profile != null) {
            getBinding().tvLandmarkCategory.setText(profile.category);
            getBinding().rowLandmarkFacts.setVisibility(View.VISIBLE);
            getBinding().tvFactEraValue.setText(profile.eraValue);
            getBinding().tvFactEraSub.setText(profile.eraSub);
            getBinding().tvFactStructureValue.setText(profile.structureValue);
            getBinding().tvFactStructureSub.setText(profile.structureSub);
            getBinding().tvFactLocationValue.setText(profile.locationValue);
            getBinding().tvFactLocationSub.setText(profile.locationSub);

            getBinding().tvLandmarkSummaryHeading.setVisibility(View.VISIBLE);
            getBinding().tvLandmarkSummary.setVisibility(View.VISIBLE);
            getBinding().tvLandmarkSummary.setText(profile.intro);

            bindHighlights(profile.highlights);
            getBinding().tvLandmarkHistoryHeading.setVisibility(View.GONE);
            getBinding().tvLandmarkDescription.setVisibility(View.GONE);

            if (profile.quote != null && !profile.quote.isEmpty()) {
                getBinding().tvLandmarkQuote.setText(profile.quote);
                getBinding().layoutLandmarkQuote.setVisibility(View.VISIBLE);
            } else {
                getBinding().layoutLandmarkQuote.setVisibility(View.GONE);
            }
            return;
        }

        // Fallback to raw API fields for any non-catalog landmark.
        getBinding().tvLandmarkCategory.setText(R.string.ai_landmark_default_category);
        getBinding().rowLandmarkFacts.setVisibility(View.GONE);
        getBinding().tvLandmarkHighlightsHeading.setVisibility(View.GONE);
        getBinding().cardLandmarkHighlights.setVisibility(View.GONE);
        getBinding().layoutLandmarkQuote.setVisibility(View.GONE);

        String summary = detail != null && detail.getSummary() != null ? detail.getSummary().trim() : "";
        String description = detail != null && detail.getDescription() != null ? detail.getDescription().trim() : "";
        if (!summary.isEmpty()) {
            getBinding().tvLandmarkSummaryHeading.setVisibility(View.VISIBLE);
            getBinding().tvLandmarkSummary.setVisibility(View.VISIBLE);
            getBinding().tvLandmarkSummary.setText(summary);
        } else if (!description.isEmpty()) {
            getBinding().tvLandmarkSummaryHeading.setVisibility(View.VISIBLE);
            getBinding().tvLandmarkSummary.setVisibility(View.VISIBLE);
            getBinding().tvLandmarkSummary.setText(description);
            description = "";
        } else {
            getBinding().tvLandmarkSummaryHeading.setVisibility(View.GONE);
            getBinding().tvLandmarkSummary.setVisibility(View.GONE);
        }

        getBinding().tvLandmarkHistoryHeading.setVisibility(description.isEmpty() ? View.GONE : View.VISIBLE);
        getBinding().tvLandmarkDescription.setVisibility(description.isEmpty() ? View.GONE : View.VISIBLE);
        getBinding().tvLandmarkDescription.setText(description);
    }

    private void bindHighlights(@NonNull List<String> highlights) {
        LinearLayout container = getBinding().containerLandmarkHighlights;
        container.removeAllViews();
        if (highlights.isEmpty()) {
            getBinding().tvLandmarkHighlightsHeading.setVisibility(View.GONE);
            getBinding().cardLandmarkHighlights.setVisibility(View.GONE);
            return;
        }
        getBinding().tvLandmarkHighlightsHeading.setVisibility(View.VISIBLE);
        getBinding().cardLandmarkHighlights.setVisibility(View.VISIBLE);

        float density = getResources().getDisplayMetrics().density;
        int dotSize = Math.round(6 * density);
        int dotTop = Math.round(7 * density);
        int dotEnd = Math.round(10 * density);
        int rowGap = Math.round(10 * density);
        int primaryColor = ContextCompat.getColor(requireContext(), R.color.primary);
        int textColor = ContextCompat.getColor(requireContext(), R.color.on_surface);

        for (int i = 0; i < highlights.size(); i++) {
            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                rowLp.topMargin = rowGap;
            }
            row.setLayoutParams(rowLp);

            View dot = new View(requireContext());
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(primaryColor);
            dot.setBackground(circle);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dotSize, dotSize);
            dotLp.topMargin = dotTop;
            dotLp.setMarginEnd(dotEnd);
            dot.setLayoutParams(dotLp);
            row.addView(dot);

            TextView tv = new TextView(requireContext());
            tv.setText(highlights.get(i));
            tv.setTextAppearance(R.style.TextAppearance_HanoiLens_BodyM);
            tv.setTextColor(textColor);
            tv.setLineSpacing(0f, 1.2f);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tv);

            container.addView(row);
        }
    }

    private void openFocusedAiChat() {
        NavController navController = NavHostFragment.findNavController(this);
        try {
            // Return directly into the existing P25 embedded AI tab on HeritageExploreFragment.
            NavBackStackEntry exploreEntry = navController.getBackStackEntry(R.id.nav_heritage_explore);
            exploreEntry.getSavedStateHandle().set(
                    HeritageExploreFragment.KEY_PENDING_TAB, HeritageExploreFragment.TAB_AI);
            if (!landmarkId.isEmpty()) {
                exploreEntry.getSavedStateHandle().set(
                        HeritageExploreFragment.KEY_PENDING_FOCUS_LANDMARK_ID, landmarkId);
                exploreEntry.getSavedStateHandle().set(
                        HeritageExploreFragment.KEY_PENDING_FOCUS_LANDMARK_NAME, landmarkName);
            }
            navController.popBackStack(R.id.nav_heritage_explore, false);
        } catch (IllegalArgumentException notOnBackStack) {
            // Fallback when P24 was opened without HeritageExploreFragment underneath.
            Bundle args = new Bundle();
            args.putInt(HeritageExploreFragment.ARG_INITIAL_TAB, HeritageExploreFragment.TAB_AI);
            if (!landmarkId.isEmpty()) {
                args.putString(HeritageExploreFragment.ARG_FOCUS_LANDMARK_ID, landmarkId);
                args.putString(HeritageExploreFragment.ARG_FOCUS_LANDMARK_NAME, landmarkName);
            }
            NavOptions options = new NavOptions.Builder()
                    .setPopUpTo(R.id.nav_landmark_info, true)
                    .build();
            navController.navigate(R.id.nav_heritage_explore, args, options);
        }
    }
}
