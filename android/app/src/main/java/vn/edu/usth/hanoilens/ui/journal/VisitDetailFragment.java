package vn.edu.usth.hanoilens.ui.journal;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.model.VisitLandmarkDto;
import vn.edu.usth.hanoilens.data.model.VisitPhotoDto;
import vn.edu.usth.hanoilens.databinding.FragmentVisitDetailBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.explore.HeritageStampAdapter;
import vn.edu.usth.hanoilens.util.StampArtworkResolver;
import vn.edu.usth.hanoilens.viewmodel.JournalViewModel;

/** P33 Chi tiết chuyến (Figma v3 2119:1387): cover, status, earned stamps, and 3-column visit photo grid. */
public class VisitDetailFragment extends BaseFragment<FragmentVisitDetailBinding> {

    public static final String ARG_VISIT_ID = "visitId";

    private JournalViewModel viewModel;
    private HeritageStampAdapter stampAdapter;
    private JournalPhotoAdapter photoAdapter;
    private String visitId;

    @Override
    protected FragmentVisitDetailBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentVisitDetailBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        visitId = getArguments() == null ? null : getArguments().getString(ARG_VISIT_ID);
        if (visitId == null) {
            NavHostFragment.findNavController(this).popBackStack();
            return;
        }
        viewModel = new ViewModelProvider(this).get(JournalViewModel.class);

        getBinding().includeVisitDetailTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        stampAdapter = new HeritageStampAdapter();
        getBinding().rvVisitDetailStamps.setLayoutManager(
                new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        getBinding().rvVisitDetailStamps.setAdapter(stampAdapter);

        photoAdapter = new JournalPhotoAdapter(false, null);
        getBinding().rvVisitDetailPhotos.setLayoutManager(new GridLayoutManager(requireContext(), 3));
        getBinding().rvVisitDetailPhotos.setAdapter(photoAdapter);

        getBinding().btnVisitCreateAlbum.setOnClickListener(v -> {
            Bundle args = new Bundle();
            args.putString(CreateAlbumFragment.ARG_PRESELECT_VISIT_ID, visitId);
            NavHostFragment.findNavController(this).navigate(R.id.nav_create_album, args);
        });
        getBinding().btnVisitDetailResume.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_heritage_explore));

        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading ->
                getBinding().progressVisitDetail.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE));
        viewModel.getVisitDetail().observe(getViewLifecycleOwner(), this::bindVisit);
        viewModel.getVisitPhotos().observe(getViewLifecycleOwner(), map -> {
            List<VisitPhotoDto> photos = map == null ? null : map.get(visitId);
            bindPhotos(photos);
        });

        viewModel.loadVisitDetail(visitId);
    }

    private void bindVisit(@Nullable VisitDetailDto visit) {
        if (visit == null) return;
        String destName = visit.getDestination() != null && visit.getDestination().getName() != null
                ? visit.getDestination().getName() : getString(R.string.journal_visits_heading);
        String date = JournalFormat.shortDate(visit.getStartedAt());
        getBinding().includeVisitDetailTopBar.getRoot().setTitle(
                date.isEmpty() ? destName : destName + " · " + date);

        JournalFormat.bindVisitStatus(getBinding().tvVisitDetailStatus, visit.getStatus());

        int unlocked = visit.getUnlockedLandmarkCount();
        int stamps = unlocked + 1;
        String range = JournalFormat.timeRange(visit.getStartedAt(), visit.getEndedAt());
        String summary = getString(R.string.visit_detail_summary, unlocked, stamps);
        getBinding().tvVisitDetailMeta.setText(range.isEmpty() ? summary : range + " · " + summary);

        List<HeritageStampAdapter.StampItem> stampItems = new ArrayList<>();
        String destId = visit.getDestination() == null ? null : visit.getDestination().getId();
        String heritageArtwork = StampArtworkResolver.forHeritage(destId, destName);
        stampItems.add(new HeritageStampAdapter.StampItem(destName, heritageArtwork, true, false));
        for (VisitLandmarkDto lm : visit.getLandmarks()) {
            String lmId = lm.getLandmarkId();
            String resolvedLabel = StampArtworkResolver.labelForLandmark(lmId);
            String lmLabel = resolvedLabel != null ? resolvedLabel : (lmId == null ? "" : lmId);
            String lmArtwork = StampArtworkResolver.forLandmark(lmId, lmLabel);
            stampItems.add(new HeritageStampAdapter.StampItem(lmLabel, lmArtwork, true, false));
        }
        stampAdapter.submitList(stampItems);

        boolean canResume = VisitDto.PAUSED.equals(visit.getStatus()) || VisitDto.ACTIVE.equals(visit.getStatus());
        getBinding().barVisitDetailResume.setVisibility(canResume ? View.VISIBLE : View.GONE);
    }

    private void bindPhotos(@Nullable List<VisitPhotoDto> photos) {
        List<JournalPhotoAdapter.PhotoTile> tiles = new ArrayList<>();
        String coverUrl = null;
        if (photos != null) {
            for (VisitPhotoDto p : photos) {
                String url = p.getDisplayUrl();
                if (coverUrl == null && url != null && !url.isEmpty()) {
                    coverUrl = url;
                }
                tiles.add(new JournalPhotoAdapter.PhotoTile(p.getId(), visitId, url));
            }
        }
        if (coverUrl != null) {
            Glide.with(getBinding().ivVisitDetailCover)
                    .load(coverUrl)
                    .placeholder(R.drawable.bg_cover_placeholder)
                    .centerCrop()
                    .into(getBinding().ivVisitDetailCover);
        }
        getBinding().tvVisitDetailPhotosHeading.setText(getString(R.string.visit_detail_photos_heading, tiles.size()));
        photoAdapter.submitList(tiles);
        getBinding().tvVisitDetailPhotosEmpty.setVisibility(tiles.isEmpty() ? View.VISIBLE : View.GONE);
    }
}
