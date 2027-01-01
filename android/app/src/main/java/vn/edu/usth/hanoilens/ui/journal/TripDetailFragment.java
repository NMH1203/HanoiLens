package vn.edu.usth.hanoilens.ui.journal;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.GridLayoutManager;
import java.util.List;
import java.util.Set;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.DestinationStampsDto;
import vn.edu.usth.hanoilens.data.model.JournalPhotoDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.databinding.FragmentTripDetailBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.TripDetailViewModel;

/**
 * P33 Chi tiết chuyến: one trip with the landmarks that were opened, the photos taken and the stamp progress of its
 * heritage. A paused trip offers "Tiếp tục chuyến" (opening the heritage page resumes it).
 */
public class TripDetailFragment extends BaseFragment<FragmentTripDetailBinding> {

    public static final String ARG_VISIT_ID = "visitId";

    private TripDetailViewModel viewModel;
    private PhotoAdapter photos;
    @Nullable
    private String currentVisitId;

    @Override
    protected FragmentTripDetailBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentTripDetailBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        final String visitId = getArguments() == null ? null : getArguments().getString(ARG_VISIT_ID);
        if (visitId == null) {
            NavHostFragment.findNavController(this).popBackStack();
            return;
        }
        currentVisitId = visitId;
        viewModel = new ViewModelProvider(this).get(TripDetailViewModel.class);
        photos = new PhotoAdapter(photo -> openPhotoViewer(visitId, photo));

        getBinding().btnTripBack.setOnClickListener(v -> NavHostFragment.findNavController(this).popBackStack());
        getBinding().btnTripRetry.setOnClickListener(v -> viewModel.retry(visitId));
        getBinding().btnTripResume.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_heritage_explore));
        getBinding().rvTripPhotos.setLayoutManager(new GridLayoutManager(requireContext(), 3));
        getBinding().rvTripPhotos.setAdapter(photos);

        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading ->
                getBinding().progressTrip.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE));
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
            boolean has = error != null && !error.isEmpty();
            getBinding().tvTripError.setText(error);
            getBinding().groupTripError.setVisibility(has ? View.VISIBLE : View.GONE);
            if (has) {
                getBinding().scrollTrip.setVisibility(View.GONE);
            }
        });
        viewModel.getVisit().observe(getViewLifecycleOwner(), visit -> {
            showVisit(visit);
            showLandmarks();
        });
        viewModel.getLandmarks().observe(getViewLifecycleOwner(), landmarks -> showLandmarks());
        viewModel.getPhotos().observe(getViewLifecycleOwner(), list -> {
            photos.submit(list);
            getBinding().tvTripPhotosEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        });
        viewModel.getStamps().observe(getViewLifecycleOwner(), this::showStamps);
        viewModel.load(visitId);
    }

    @Override
    public void onResume() {
        super.onResume();
        // On initial load visit is null (load() fetches photos once visit arrives); on return from P34/P35
        // visit is already cached, so refreshPhotos() immediately pulls newly edited or deleted thumbnails.
        if (currentVisitId != null && viewModel != null && viewModel.getVisit().getValue() != null) {
            viewModel.refreshPhotos(currentVisitId);
        }
    }

    private void openPhotoViewer(@NonNull String visitId, @NonNull JournalPhotoDto photo) {
        if (!isAdded() || photo.getId() == null || photo.getId().trim().isEmpty()) {
            return;
        }
        androidx.navigation.NavController nav = NavHostFragment.findNavController(this);
        if (nav.getCurrentDestination() != null && nav.getCurrentDestination().getId() != R.id.nav_trip_detail) {
            return;
        }
        Bundle args = new Bundle();
        args.putString(PhotoViewerFragment.ARG_PHOTO_ID, photo.getId());
        args.putString(PhotoViewerFragment.ARG_VISIT_ID, visitId);
        VisitDetailDto visit = viewModel.getVisit().getValue();
        if (visit != null) {
            if (visit.getDestination() != null && visit.getDestination().getId() != null) {
                args.putString(PhotoViewerFragment.ARG_DESTINATION_ID, visit.getDestination().getId());
            }
            String destName = JournalFormat.heritageName(requireContext(), visit);
            if (!destName.trim().isEmpty()) {
                args.putString(PhotoViewerFragment.ARG_DESTINATION_NAME, destName);
            }
        }
        nav.navigate(R.id.nav_photo_viewer, args);
    }

    private void showVisit(@Nullable VisitDetailDto visit) {
        if (visit == null) {
            return;
        }
        getBinding().scrollTrip.setVisibility(View.VISIBLE);
        getBinding().tvTripTitle.setText(JournalFormat.heritageName(requireContext(), visit));
        getBinding().tvTripWhenDetail.setText(JournalFormat.when(requireContext(), visit));
        getBinding().tvTripProgressDetail.setText(JournalFormat.progress(requireContext(), visit));
        getBinding().tvTripStatusChip.setText(JournalFormat.statusLabel(visit.getStatus()));
        getBinding().tvTripStatusChip.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(), JournalFormat.statusColor(visit.getStatus()))));
        getBinding().btnTripResume.setVisibility(VisitDto.PAUSED.equals(visit.getStatus()) ? View.VISIBLE : View.GONE);
    }

    private void showStamps(@Nullable DestinationStampsDto group) {
        if (group == null) {
            return;
        }
        getBinding().tvTripStamps.setVisibility(View.VISIBLE);
        getBinding().tvTripStamps.setText(getString(R.string.jr_trip_stamps, group.collected(), group.total()));
    }

    /** One row per landmark of the heritage: opened on this trip or not. */
    private void showLandmarks() {
        VisitDetailDto visit = viewModel.getVisit().getValue();
        List<LandmarkDto> landmarks = viewModel.getLandmarks().getValue();
        if (visit == null || landmarks == null || getView() == null) {
            return;
        }
        Set<String> opened = visit.unlockedLandmarkIds();
        getBinding().layoutTripLandmarks.removeAllViews();
        for (LandmarkDto landmark : landmarks) {
            boolean isOpen = opened.contains(landmark.getId());
            TextView row = new TextView(requireContext());
            row.setText(landmark.getName() + " — " + getString(isOpen
                    ? R.string.jr_trip_landmark_open : R.string.jr_trip_landmark_locked));
            row.setTextColor(ContextCompat.getColor(requireContext(), isOpen ? R.color.success : R.color.locked));
            row.setPadding(0, 8, 0, 8);
            getBinding().layoutTripLandmarks.addView(row);
        }
    }
}
