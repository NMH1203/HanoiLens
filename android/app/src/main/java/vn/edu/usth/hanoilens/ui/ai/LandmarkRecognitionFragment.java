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
import vn.edu.usth.hanoilens.data.model.RecognitionResultDto;
import vn.edu.usth.hanoilens.databinding.FragmentLandmarkRecognitionBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.LandmarkRecognitionViewModel;
import vn.edu.usth.hanoilens.viewmodel.LandmarkRecognitionViewModel.ScreenState;

/**
 * P23 Landmark Recognition screen (UI_DESIGN §11.4 D / T37).
 *
 * <p>Classifies an uploaded visit photo ({@code POST /v1/ai/recognize-landmark}), presents
 * {@code RECOGNIZED} with confidence badge and unlock action ({@code PUT /v1/visits/{visitId}/landmarks/{landmarkId}})
 * leading into {@link LandmarkInfoFragment} (P24), or handles {@code UNKNOWN} and HTTP 503 states gracefully.
 */
public class LandmarkRecognitionFragment extends BaseFragment<FragmentLandmarkRecognitionBinding> {

    public static final String ARG_PHOTO_ID = "photoId";
    public static final String ARG_PHOTO_URI = "photoUri";
    public static final String ARG_VISIT_ID = "visitId";
    public static final String ARG_DESTINATION_ID = "destinationId";
    public static final String ARG_DESTINATION_NAME = "destinationName";

    private LandmarkRecognitionViewModel viewModel;
    private String photoId = "";
    private String photoUri;
    private String visitId;
    private String destinationId;
    private String destinationName;

    @Override
    protected FragmentLandmarkRecognitionBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentLandmarkRecognitionBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(LandmarkRecognitionViewModel.class);

        Bundle args = getArguments() == null ? new Bundle() : getArguments();
        photoId = args.getString(ARG_PHOTO_ID, "");
        photoUri = args.getString(ARG_PHOTO_URI, null);
        visitId = args.getString(ARG_VISIT_ID, null);
        destinationId = args.getString(ARG_DESTINATION_ID, null);
        destinationName = args.getString(ARG_DESTINATION_NAME, "");

        getBinding().includeRecTopBar.getRoot().setTitle(R.string.ai_rec_title);
        getBinding().includeRecTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        getBinding().tvRecPhotoId.setText(photoId);
        if (photoUri != null && !photoUri.isEmpty()) {
            Glide.with(getBinding().ivRecPhoto)
                    .load(photoUri)
                    .centerCrop()
                    .into(getBinding().ivRecPhoto);
        }

        getBinding().btnRecUnlock.setOnClickListener(v ->
                viewModel.unlockRecognizedLandmark(visitId));

        observeViewModel();

        if (savedInstanceState == null && !photoId.isEmpty()) {
            viewModel.startRecognition(photoId);
        }
    }

    private void observeViewModel() {
        viewModel.getState().observe(getViewLifecycleOwner(), this::renderState);

        viewModel.getUnlocking().observe(getViewLifecycleOwner(), unlocking -> {
            if (getView() == null) return;
            boolean busy = Boolean.TRUE.equals(unlocking);
            getBinding().btnRecUnlock.setEnabled(!busy);
            if (busy) {
                getBinding().btnRecUnlock.setText(R.string.ai_rec_unlocking);
            } else {
                bindRecognizedCard();
            }
        });

        viewModel.getLandmarkDetail().observe(getViewLifecycleOwner(), detail -> {
            if (getView() == null) return;
            bindRecognizedCard();
            if (detail != null
                    && (photoUri == null || photoUri.isEmpty())
                    && detail.getImageUrl() != null) {
                Glide.with(getBinding().ivRecPhoto)
                        .load(detail.getImageUrl())
                        .centerCrop()
                        .into(getBinding().ivRecPhoto);
            }
        });

        viewModel.getUnlockedNavigation().observe(getViewLifecycleOwner(), event -> {
            if (event == null) return;
            LandmarkDetailDto detail = event.getContentIfNotHandled();
            if (detail == null) return;

            RecognitionResultDto rec = viewModel.getRecognition().getValue();
            float confidence = rec == null ? -1f : (float) rec.getConfidence();

            Bundle args = new Bundle();
            args.putString(LandmarkInfoFragment.ARG_LANDMARK_ID, detail.getId());
            args.putString(LandmarkInfoFragment.ARG_DESTINATION_ID,
                    destinationId != null ? destinationId : detail.getDestinationId());
            args.putString(LandmarkInfoFragment.ARG_DESTINATION_NAME, destinationName);
            args.putFloat(LandmarkInfoFragment.ARG_CONFIDENCE, confidence);
            args.putBoolean(LandmarkInfoFragment.ARG_JUST_UNLOCKED,
                    visitId != null && !visitId.isEmpty());
            if (photoUri != null) {
                args.putString(LandmarkInfoFragment.ARG_PHOTO_URI, photoUri);
            }
            NavHostFragment.findNavController(this)
                    .navigate(R.id.action_recognition_to_landmark_info, args);
        });
    }

    private void renderState(@Nullable ScreenState state) {
        if (getView() == null || state == null) return;

        getBinding().cardStateRecognizing.setVisibility(
                state == ScreenState.RECOGNIZING ? View.VISIBLE : View.GONE);
        getBinding().cardStateRecognized.setVisibility(
                state == ScreenState.RECOGNIZED ? View.VISIBLE : View.GONE);
        getBinding().cardStateFallback.setVisibility(
                (state == ScreenState.UNKNOWN
                        || state == ScreenState.AI_UNAVAILABLE
                        || state == ScreenState.ERROR)
                        ? View.VISIBLE : View.GONE);

        if (state == ScreenState.RECOGNIZED) {
            bindRecognizedCard();
        } else if (state == ScreenState.UNKNOWN) {
            getBinding().tvFallbackTitle.setText(R.string.ai_rec_unknown_title);
            getBinding().tvFallbackBody.setText(R.string.ai_rec_unknown_body);
            getBinding().btnFallbackPrimary.setText(R.string.ai_rec_back_to_map);
            getBinding().btnFallbackPrimary.setOnClickListener(v ->
                    NavHostFragment.findNavController(this).popBackStack());
            getBinding().btnFallbackSecondary.setText(R.string.ai_rec_retake);
            getBinding().btnFallbackSecondary.setOnClickListener(v ->
                    NavHostFragment.findNavController(this).popBackStack());
        } else if (state == ScreenState.AI_UNAVAILABLE) {
            getBinding().tvFallbackTitle.setText(R.string.ai_rec_unavailable_title);
            getBinding().tvFallbackBody.setText(R.string.ai_rec_unavailable_body);
            getBinding().btnFallbackPrimary.setText(R.string.ai_rec_back_to_map);
            getBinding().btnFallbackPrimary.setOnClickListener(v ->
                    NavHostFragment.findNavController(this).popBackStack());
            getBinding().btnFallbackSecondary.setText(R.string.action_retry);
            getBinding().btnFallbackSecondary.setOnClickListener(v ->
                    viewModel.startRecognition(photoId));
        } else if (state == ScreenState.ERROR) {
            getBinding().tvFallbackTitle.setText(R.string.state_server_error_title);
            String err = viewModel.getErrorMessage().getValue();
            getBinding().tvFallbackBody.setText(
                    err != null ? err : getString(R.string.state_server_error_body));
            getBinding().btnFallbackPrimary.setText(R.string.action_retry);
            getBinding().btnFallbackPrimary.setOnClickListener(v ->
                    viewModel.startRecognition(photoId));
            getBinding().btnFallbackSecondary.setText(R.string.action_back);
            getBinding().btnFallbackSecondary.setOnClickListener(v ->
                    NavHostFragment.findNavController(this).popBackStack());
        }
    }

    private void bindRecognizedCard() {
        RecognitionResultDto rec = viewModel.getRecognition().getValue();
        LandmarkDetailDto detail = viewModel.getLandmarkDetail().getValue();
        if (rec != null) {
            getBinding().tvRecConfidence.setText(
                    viewModel.formatConfidenceLabel(rec.getConfidence()));
        }
        String landmarkName = detail != null && detail.getName() != null
                ? detail.getName()
                : (rec != null && rec.getLandmarkId() != null ? rec.getLandmarkId() : "");
        getBinding().tvRecLandmarkName.setText(landmarkName);

        String summary = detail != null && detail.getSummary() != null
                ? detail.getSummary()
                : (detail != null && detail.getDescription() != null ? detail.getDescription() : "");
        getBinding().tvRecLandmarkSummary.setText(summary);
        getBinding().tvRecLandmarkSummary.setVisibility(
                summary.isEmpty() ? View.GONE : View.VISIBLE);

        if (visitId != null && !visitId.isEmpty() && !landmarkName.isEmpty()) {
            getBinding().btnRecUnlock.setText(
                    getString(R.string.ai_rec_unlock_cta_format, landmarkName));
        } else {
            getBinding().btnRecUnlock.setText(R.string.ai_rec_view_info_cta);
        }
    }
}
