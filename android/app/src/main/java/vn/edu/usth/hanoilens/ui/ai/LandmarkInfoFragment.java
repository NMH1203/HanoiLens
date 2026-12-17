package vn.edu.usth.hanoilens.ui.ai;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import com.bumptech.glide.Glide;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.LandmarkDetailDto;
import vn.edu.usth.hanoilens.databinding.FragmentLandmarkInfoBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.LandmarkRecognitionViewModel;

/**
 * P24 Landmark Info screen (UI_DESIGN §11.4 D / T37).
 *
 * <p>Displays cultural history, human-readable recognition confidence badge, landmark stamp status,
 * and the primary "Hỏi AI về công trình này" button launching focused RAG Q&amp;A (P25).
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

        getBinding().tvStampStatus.setText(justUnlocked
                ? R.string.ai_landmark_stamp_new
                : R.string.ai_landmark_stamp_collected);

        if (photoUri != null && !photoUri.isEmpty()) {
            Glide.with(getBinding().ivLandmarkHero)
                    .load(photoUri)
                    .centerCrop()
                    .into(getBinding().ivLandmarkHero);
        }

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

        String summary = detail.getSummary() == null ? "" : detail.getSummary().trim();
        getBinding().tvLandmarkSummary.setText(summary);
        getBinding().tvLandmarkSummary.setVisibility(summary.isEmpty() ? View.GONE : View.VISIBLE);
        getBinding().tvLandmarkSummaryHeading.setVisibility(
                summary.isEmpty() ? View.GONE : View.VISIBLE);

        String description = detail.getDescription() == null ? "" : detail.getDescription().trim();
        getBinding().tvLandmarkDescription.setText(description);
        getBinding().tvLandmarkDescription.setVisibility(
                description.isEmpty() ? View.GONE : View.VISIBLE);
        getBinding().tvLandmarkHistoryHeading.setVisibility(
                description.isEmpty() ? View.GONE : View.VISIBLE);

        if ((photoUri == null || photoUri.isEmpty())
                && detail.getImageUrl() != null
                && !detail.getImageUrl().isEmpty()) {
            Glide.with(getBinding().ivLandmarkHero)
                    .load(detail.getImageUrl())
                    .centerCrop()
                    .into(getBinding().ivLandmarkHero);
        }
    }

    private void openFocusedAiChat() {
        Bundle args = new Bundle();
        args.putString(HistoricalRagChatFragment.ARG_DESTINATION_ID, destinationId);
        args.putString(HistoricalRagChatFragment.ARG_DESTINATION_NAME,
                destinationName.isEmpty() ? landmarkName : destinationName);
        args.putString(HistoricalRagChatFragment.ARG_LANDMARK_ID, landmarkId);
        args.putString(HistoricalRagChatFragment.ARG_LANDMARK_NAME, landmarkName);
        args.putBoolean(HistoricalRagChatFragment.ARG_FROM_LANDMARK_INFO, true);
        NavHostFragment.findNavController(this)
                .navigate(R.id.action_landmark_info_to_ai_chat, args);
    }
}
