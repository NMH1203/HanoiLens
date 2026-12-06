package vn.edu.usth.hanoilens.ui.explore;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import com.bumptech.glide.Glide;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.DestinationDetailDto;
import vn.edu.usth.hanoilens.data.model.GeoPointDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.databinding.FragmentHeritagePreviewBinding;
import vn.edu.usth.hanoilens.ui.ai.HistoricalRagChatFragment;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.util.HeritageLabels;
import vn.edu.usth.hanoilens.location.TrackingTarget;
import vn.edu.usth.hanoilens.viewmodel.HeritagePreviewViewModel;

/**
 * P10 Heritage preview: history, landmarks, "Hỏi AI về di sản này" and "Chỉ đường".
 * There is deliberately no "mark" button: arriving at a heritage starts the visit and unlocks it automatically (ADR 011, docs/API.md §7).
 */
public class HeritagePreviewFragment extends BaseFragment<FragmentHeritagePreviewBinding> {

    public static final String ARG_DESTINATION_ID = "destinationId";

    private final DirectionsFlow directionsFlow = new DirectionsFlow(this);
    private HeritagePreviewViewModel viewModel;
    private LandmarkAdapter landmarkAdapter;

    @Override
    protected FragmentHeritagePreviewBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentHeritagePreviewBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(HeritagePreviewViewModel.class);

        String destinationId = requireArguments().getString(ARG_DESTINATION_ID);
        if (destinationId == null) {
            NavHostFragment.findNavController(this).popBackStack();
            return;
        }

        getBinding().includePreviewTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        landmarkAdapter = new LandmarkAdapter();
        getBinding().rvPreviewLandmarks.setLayoutManager(new LinearLayoutManager(requireContext()));
        getBinding().rvPreviewLandmarks.setAdapter(landmarkAdapter);
        getBinding().btnPreviewLandmarksRetry.setOnClickListener(v -> viewModel.retryLandmarks());

        TrackingBannerController.bind(this, getBinding().includePreviewTracking, destinationId);

        setupObservers();
        viewModel.init(destinationId);
    }

    private void setupObservers() {
        viewModel.getDetail().observe(getViewLifecycleOwner(), this::bindDetail);
        viewModel.getLandmarks().observe(getViewLifecycleOwner(), this::bindLandmarks);
        viewModel.getLandmarksFailed().observe(getViewLifecycleOwner(), failed -> renderLandmarksState());
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading -> {
            boolean hasDetail = viewModel.getDetail().getValue() != null;
            getBinding().progressPreviewLoading.setVisibility(
                    Boolean.TRUE.equals(loading) && !hasDetail ? View.VISIBLE : View.GONE);
            if (Boolean.TRUE.equals(loading)) getBinding().layoutPreviewState.setVisibility(View.GONE);
        });
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
            if (error == null || error.isEmpty()) return;
            showState(R.string.state_server_error_title, R.string.state_server_error_body,
                    R.string.action_retry, v -> viewModel.retry());
        });
        viewModel.getNotFound().observe(getViewLifecycleOwner(), notFound -> {
            if (!Boolean.TRUE.equals(notFound)) return;
            showState(R.string.preview_not_found_title, R.string.preview_not_found_body,
                    R.string.preview_back_to_explore,
                    v -> NavHostFragment.findNavController(this).popBackStack(R.id.nav_explore, false));
        });
    }

    private void showState(int titleRes, int bodyRes, int actionRes, View.OnClickListener action) {
        getBinding().scrollPreviewContent.setVisibility(View.GONE);
        getBinding().btnPreviewDirections.setEnabled(false);
        getBinding().layoutPreviewState.setVisibility(View.VISIBLE);
        getBinding().tvPreviewStateTitle.setText(titleRes);
        getBinding().tvPreviewStateBody.setText(bodyRes);
        getBinding().btnPreviewStateAction.setText(actionRes);
        getBinding().btnPreviewStateAction.setOnClickListener(action);
    }

    private void bindDetail(@Nullable DestinationDetailDto detail) {
        if (detail == null) return;
        getBinding().layoutPreviewState.setVisibility(View.GONE);
        getBinding().scrollPreviewContent.setVisibility(View.VISIBLE);

        getBinding().includePreviewTopBar.getRoot().setTitle(detail.getName());
        getBinding().tvPreviewName.setText(detail.getName());
        getBinding().tvPreviewMeta.setText(
                HeritageLabels.districtAndArea(requireContext(), detail.getDistrict(), detail.getArea()));
        bindFacts(detail);
        setTextOrHide(getBinding().tvPreviewSummary, null, detail.getSummary());
        setTextOrHide(getBinding().tvPreviewHistory, getBinding().tvPreviewHistoryHeading, detail.getDescription());
        setTextOrHide(getBinding().tvPreviewArchitecture, getBinding().tvPreviewArchitectureHeading,
                detail.getArchitecture());
        setTextOrHide(getBinding().tvPreviewSignificance, getBinding().tvPreviewSignificanceHeading,
                detail.getSignificance());
        Glide.with(getBinding().ivPreviewHero)
                .load(detail.getCoverImageUrl())
                .centerCrop()
                .into(getBinding().ivPreviewHero);

        // "Hỏi AI về di sản này": always available, even when the AI service is down (that is handled in the chat screen).
        getBinding().btnPreviewAskAi.setOnClickListener(v -> {
            Bundle args = new Bundle();
            args.putString(HistoricalRagChatFragment.ARG_DESTINATION_ID, detail.getId());
            args.putString(HistoricalRagChatFragment.ARG_DESTINATION_NAME, detail.getName());
            NavHostFragment.findNavController(this).navigate(R.id.action_heritage_preview_to_ai_chat, args);
        });

        // "Chỉ đường" (ADR 013): arm one on-device geofence for this heritage, then open the external map app.
        // Only the heritage's public centre is used here; the user's position is never read by this screen.
        final GeoPointDto center = detail.getGeofence() == null ? null : detail.getGeofence().getCenter();
        final Integer radius = detail.getGeofence() == null ? null : detail.getGeofence().getRadiusMeters();
        getBinding().btnPreviewDirections.setEnabled(center != null);
        getBinding().btnPreviewDirections.setOnClickListener(v -> {
            if (center == null) return;
            directionsFlow.start(new DirectionsFlow.Request(detail.getId(), detail.getName(),
                    center.getLatitude(), center.getLongitude(),
                    radius == null ? TrackingTarget.FALLBACK_RADIUS_METERS : radius));
        });
    }

    private void bindFacts(@NonNull DestinationDetailDto detail) {
        StringBuilder facts = new StringBuilder();
        Integer minutes = detail.getEstimatedMinutes();
        if (minutes != null && minutes > 0) {
            facts.append(getString(R.string.heritage_minutes_format, minutes));
        }
        String bestTime = HeritageLabels.bestTime(requireContext(), detail.getBestTime());
        if (bestTime != null) {
            if (facts.length() > 0) facts.append(getString(R.string.heritage_facts_separator));
            facts.append(getString(R.string.heritage_best_time_format, bestTime));
        }
        getBinding().tvPreviewFacts.setText(facts);
        getBinding().tvPreviewFacts.setVisibility(facts.length() == 0 ? View.GONE : View.VISIBLE);
    }

    private void bindLandmarks(@Nullable List<LandmarkDto> landmarks) {
        landmarkAdapter.submitList(landmarks);
        renderLandmarksState();
    }

    /** E7 (no landmarks) and a section-level error that leaves the rest of the page usable. */
    private void renderLandmarksState() {
        if (getView() == null) return;
        List<LandmarkDto> landmarks = viewModel.getLandmarks().getValue();
        boolean failed = Boolean.TRUE.equals(viewModel.getLandmarksFailed().getValue());
        boolean loaded = landmarks != null;
        if (failed && !(loaded && !landmarks.isEmpty())) {
            getBinding().layoutPreviewLandmarksState.setVisibility(View.VISIBLE);
            getBinding().tvPreviewLandmarksState.setText(R.string.preview_landmarks_error);
            getBinding().btnPreviewLandmarksRetry.setVisibility(View.VISIBLE);
        } else if (loaded && landmarks.isEmpty()) {
            getBinding().layoutPreviewLandmarksState.setVisibility(View.VISIBLE);
            getBinding().tvPreviewLandmarksState.setText(R.string.preview_landmarks_empty);
            getBinding().btnPreviewLandmarksRetry.setVisibility(View.GONE);
        } else {
            getBinding().layoutPreviewLandmarksState.setVisibility(View.GONE);
        }
    }

    private static void setTextOrHide(@NonNull TextView body, @Nullable TextView heading, @Nullable String text) {
        boolean has = text != null && !text.trim().isEmpty();
        body.setText(has ? text : "");
        body.setVisibility(has ? View.VISIBLE : View.GONE);
        if (heading != null) heading.setVisibility(has ? View.VISIBLE : View.GONE);
    }
}
