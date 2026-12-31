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
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.DestinationDetailDto;
import vn.edu.usth.hanoilens.data.model.GeoPointDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.repository.AuthRepository;
import vn.edu.usth.hanoilens.databinding.FragmentHeritagePreviewBinding;
import vn.edu.usth.hanoilens.ui.ai.HistoricalRagChatFragment;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.location.GeofenceManager;
import vn.edu.usth.hanoilens.util.HeritageLabels;
import vn.edu.usth.hanoilens.util.StampArtworkResolver;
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
    private AuthRepository authRepository;
    private LandmarkAdapter landmarkAdapter;
    private HeritageStampAdapter stampAdapter;
    private TrackingTarget trackingTarget;
    private String currentDestinationId;
    private boolean heritageStampCollected;
    private final Set<String> collectedLandmarkIds = new HashSet<>();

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
        currentDestinationId = destinationId;
        authRepository = new AuthRepository(requireContext());

        getBinding().includePreviewTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        landmarkAdapter = new LandmarkAdapter();
        getBinding().rvPreviewLandmarks.setLayoutManager(new LinearLayoutManager(requireContext()));
        getBinding().rvPreviewLandmarks.setAdapter(landmarkAdapter);
        stampAdapter = new HeritageStampAdapter();
        getBinding().rvPreviewStamps.setLayoutManager(
                new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        getBinding().rvPreviewStamps.setAdapter(stampAdapter);
        getBinding().btnPreviewLandmarksRetry.setOnClickListener(v -> viewModel.retryLandmarks());

        TrackingBannerController.bind(this, getBinding().includePreviewTracking, destinationId);
        GeofenceManager.getInstance(requireContext()).getActiveTarget().observe(getViewLifecycleOwner(), target -> {
            trackingTarget = target;
            renderActions();
        });

        setupObservers();
        viewModel.init(destinationId);
    }

    private void setupObservers() {
        viewModel.getDetail().observe(getViewLifecycleOwner(), this::bindDetail);
        viewModel.getOpenVisit().observe(getViewLifecycleOwner(), visit -> renderActions());
        viewModel.getEndingVisit().observe(getViewLifecycleOwner(), ending -> renderActions());
        viewModel.getEndResult().observe(getViewLifecycleOwner(), event -> {
            Boolean success = event == null ? null : event.getContentIfNotHandled();
            if (success != null) {
                Snackbar.make(requireView(), success ? R.string.preview_visit_ended : R.string.visit_flow_action_error,
                        Snackbar.LENGTH_LONG).show();
            }
        });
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

    @Override
    public void onResume() {
        super.onResume();
        if (viewModel != null) viewModel.refreshOpenVisit();
        loadCollectedStamps();
    }

    private void loadCollectedStamps() {
        if (authRepository == null || currentDestinationId == null || !authRepository.hasSession()) {
            heritageStampCollected = false;
            collectedLandmarkIds.clear();
            return;
        }
        authRepository.fetchStampCollection(new AuthRepository.CallbackResult<List<AuthRepository.StampGroup>>() {
            @Override
            public void onSuccess(@Nullable List<AuthRepository.StampGroup> groups) {
                if (getView() == null || groups == null) return;
                heritageStampCollected = false;
                collectedLandmarkIds.clear();
                for (AuthRepository.StampGroup group : groups) {
                    if (currentDestinationId.equalsIgnoreCase(group.destinationId)) {
                        heritageStampCollected = group.heritageStamp != null && group.heritageStamp.collected;
                        for (AuthRepository.StampEntry entry : group.landmarkStamps) {
                            if (entry.collected && entry.landmarkId != null) {
                                collectedLandmarkIds.add(entry.landmarkId);
                            }
                        }
                        break;
                    }
                }
                renderStamps(viewModel.getDetail().getValue(), viewModel.getLandmarks().getValue());
            }

            @Override
            public void onError(@NonNull AuthRepository.AuthError error) {
                // Keep default locked preview state when offline or unauthenticated.
            }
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
        String overview = detail.getSummary() != null && !detail.getSummary().trim().isEmpty()
                ? detail.getSummary() : detail.getDescription();
        setTextOrHide(getBinding().tvPreviewSummary, null, overview);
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

        renderStamps(detail, viewModel.getLandmarks().getValue());
        renderActions();
    }

    private void renderActions() {
        if (getView() == null) return;
        DestinationDetailDto detail = viewModel.getDetail().getValue();
        VisitDto visit = viewModel.getOpenVisit().getValue();
        boolean sameVisit = detail != null && visit != null && visit.isOpenForDestination(detail.getId());
        boolean ending = Boolean.TRUE.equals(viewModel.getEndingVisit().getValue());
        getBinding().btnPreviewFinishVisit.setVisibility(sameVisit ? View.VISIBLE : View.GONE);
        getBinding().btnPreviewFinishVisit.setEnabled(sameVisit && !ending);
        if (sameVisit) {
            getBinding().btnPreviewDirections.setText(R.string.preview_open_visit);
            getBinding().btnPreviewDirections.setIconResource(R.drawable.ic_arrow_forward);
            getBinding().btnPreviewDirections.setEnabled(!ending);
            getBinding().btnPreviewDirections.setOnClickListener(v -> NavHostFragment.findNavController(this)
                    .navigate(R.id.action_heritage_preview_to_heritage_explore));
            getBinding().btnPreviewFinishVisit.setOnClickListener(v ->
                    new MaterialAlertDialogBuilder(requireContext())
                            .setTitle(R.string.visit_flow_finish_title)
                            .setMessage(R.string.visit_flow_finish_message)
                            .setPositiveButton(R.string.visit_flow_finish, (dialog, which) -> viewModel.endVisit(visit.getId()))
                            .setNegativeButton(R.string.visit_flow_cancel, null)
                            .show());
            return;
        }

        boolean tracking = detail != null && detail.getId() != null && trackingTarget != null
                && detail.getId().equals(trackingTarget.getDestinationId());
        getBinding().btnPreviewDirections.setText(tracking ? R.string.preview_reopen_directions : R.string.preview_directions);
        getBinding().btnPreviewDirections.setIconResource(R.drawable.ic_directions_walk);
        GeoPointDto center = detail == null || detail.getGeofence() == null ? null : detail.getGeofence().getCenter();
        Integer radius = detail == null || detail.getGeofence() == null ? null : detail.getGeofence().getRadiusMeters();
        getBinding().btnPreviewDirections.setEnabled(center != null);
        getBinding().btnPreviewDirections.setOnClickListener(v -> {
            if (center == null) return;
            DirectionsFlow.Request request = new DirectionsFlow.Request(detail.getId(), detail.getName(),
                    center.getLatitude(), center.getLongitude(),
                    radius == null ? TrackingTarget.FALLBACK_RADIUS_METERS : radius);
            if (tracking) {
                directionsFlow.reopen(request);
            } else {
                directionsFlow.start(request);
            }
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
        getBinding().layoutPreviewStamps.setVisibility(landmarks != null ? View.VISIBLE : View.GONE);
        renderStamps(viewModel.getDetail().getValue(), landmarks);
        renderLandmarksState();
    }

    private void renderStamps(@Nullable DestinationDetailDto detail, @Nullable List<LandmarkDto> landmarks) {
        if (stampAdapter == null || detail == null || getView() == null) return;
        List<HeritageStampAdapter.StampItem> collected = new ArrayList<>();
        List<HeritageStampAdapter.StampItem> lockedWithArt = new ArrayList<>();
        List<HeritageStampAdapter.StampItem> lockedWithoutArt = new ArrayList<>();

        VisitDto visit = viewModel.getOpenVisit().getValue();
        boolean heritageCollected = heritageStampCollected
                || (visit != null && visit.isOpenForDestination(detail.getId()));
        String heritageArt = StampArtworkResolver.forHeritage(detail.getId(), detail.getName());
        HeritageStampAdapter.StampItem heritageStamp = new HeritageStampAdapter.StampItem(
                detail.getName(), heritageArt, heritageCollected, false);
        if (heritageCollected) {
            collected.add(heritageStamp);
        } else if (heritageArt != null) {
            lockedWithArt.add(heritageStamp);
        } else {
            lockedWithoutArt.add(heritageStamp);
        }

        if (landmarks != null) {
            for (LandmarkDto lm : landmarks) {
                boolean isCollected = lm.getId() != null && collectedLandmarkIds.contains(lm.getId());
                String art = StampArtworkResolver.forLandmark(lm.getId(), lm.getName());
                HeritageStampAdapter.StampItem item = new HeritageStampAdapter.StampItem(
                        lm.getName(), art, isCollected, false);
                if (isCollected) {
                    collected.add(item);
                } else if (art != null) {
                    lockedWithArt.add(item);
                } else {
                    lockedWithoutArt.add(item);
                }
            }
        }

        int totalStamps = (landmarks == null ? 0 : landmarks.size()) + 1;
        getBinding().tvPreviewStampsHeading.setText(
                getString(R.string.preview_stamps_heading, collected.size(), totalStamps));

        List<HeritageStampAdapter.StampItem> ordered = new ArrayList<>(totalStamps);
        ordered.addAll(collected);
        ordered.addAll(lockedWithArt);
        ordered.addAll(lockedWithoutArt);
        stampAdapter.submitList(ordered);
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
