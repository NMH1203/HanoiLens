package vn.edu.usth.hanoilens.ui.explore;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.HeritageDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.databinding.FragmentHeritageExploreInfoBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.util.HeritageLabels;
import vn.edu.usth.hanoilens.util.StampArtworkResolver;
import vn.edu.usth.hanoilens.viewmodel.VisitViewModel;

/** P18, tab 1/5: concise on-site heritage info, progress, stamps, and quick visit facts (Figma v3 2111:196). */
public class HeritageInfoFragment extends BaseFragment<FragmentHeritageExploreInfoBinding> {

    private HeritageStampAdapter stampAdapter;
    private VisitViewModel viewModel;

    @Override
    protected FragmentHeritageExploreInfoBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentHeritageExploreInfoBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireParentFragment()).get(VisitViewModel.class);

        getBinding().includeHeritageInfoTopBar.getRoot().setNavigationOnClickListener(v -> {
            if (getParentFragment() instanceof HeritageExploreFragment) {
                ((HeritageExploreFragment) getParentFragment()).showPauseDialog();
            }
        });

        stampAdapter = new HeritageStampAdapter();
        getBinding().rvHeritageStamps.setLayoutManager(
                new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        getBinding().rvHeritageStamps.setAdapter(stampAdapter);

        View.OnClickListener openLandmarks = v -> {
            if (getParentFragment() instanceof HeritageExploreFragment) {
                ((HeritageExploreFragment) getParentFragment()).selectTab(HeritageExploreFragment.TAB_LANDMARKS);
            }
        };
        getBinding().cardHeritageInfoProgress.setOnClickListener(openLandmarks);
        getBinding().btnHeritageStampsAll.setOnClickListener(openLandmarks);

        viewModel.getHeritage().observe(getViewLifecycleOwner(), heritage -> {
            bindHeritage(heritage);
            renderStamps();
        });
        viewModel.getVisit().observe(getViewLifecycleOwner(), visit -> {
            bindVisit(visit);
            renderStamps();
        });
        viewModel.getLandmarks().observe(getViewLifecycleOwner(), landmarks -> renderStamps());
    }

    private void bindHeritage(@Nullable HeritageDto heritage) {
        if (heritage == null) {
            return;
        }
        getBinding().includeHeritageInfoTopBar.getRoot().setTitle(heritage.getName());
        getBinding().tvHeritageInfoTitle.setText(heritage.getName());

        String location = HeritageLabels.districtAndArea(requireContext(), heritage.getDistrict(), heritage.getArea());
        getBinding().tvHeritageInfoMeta.setText(location);
        getBinding().tvHeritageInfoMeta.setVisibility(location.isEmpty() ? View.GONE : View.VISIBLE);

        if (heritage.getCoverImageUrl() != null && !heritage.getCoverImageUrl().trim().isEmpty()) {
            Glide.with(getBinding().ivHeritageInfoHero)
                    .load(heritage.getCoverImageUrl())
                    .placeholder(R.drawable.bg_cover_placeholder)
                    .centerCrop()
                    .into(getBinding().ivHeritageInfoHero);
        } else {
            getBinding().ivHeritageInfoHero.setImageResource(R.drawable.bg_cover_placeholder);
        }

        String bestTime = HeritageLabels.bestTime(requireContext(), heritage.getBestTime());
        boolean hasLoc = !location.isEmpty();
        boolean hasBest = bestTime != null && !bestTime.isEmpty();
        boolean hasDuration = heritage.getEstimatedMinutes() > 0;

        getBinding().rowInfoLocation.setVisibility(hasLoc ? View.VISIBLE : View.GONE);
        getBinding().tvInfoLocationValue.setText(location);
        getBinding().rowInfoBestTime.setVisibility(hasBest ? View.VISIBLE : View.GONE);
        getBinding().tvInfoBestTimeValue.setText(bestTime == null ? "" : bestTime);
        getBinding().rowInfoDuration.setVisibility(hasDuration ? View.VISIBLE : View.GONE);
        if (hasDuration) {
            getBinding().tvInfoDurationValue.setText(
                    getString(R.string.heritage_info_duration_value, heritage.getEstimatedMinutes()));
        }
        getBinding().dividerInfo1.setVisibility(hasLoc && (hasBest || hasDuration) ? View.VISIBLE : View.GONE);
        getBinding().dividerInfo2.setVisibility(hasBest && hasDuration ? View.VISIBLE : View.GONE);
        getBinding().sectionVisitInfo.setVisibility(hasLoc || hasBest || hasDuration ? View.VISIBLE : View.GONE);

        String intro = firstNonEmpty(heritage.getSummary(), heritage.getDescription());
        getBinding().tvHeritageInfoSummary.setText(intro);
        getBinding().sectionHeritageIntro.setVisibility(intro.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void bindVisit(@Nullable VisitDetailDto visit) {
        if (visit == null) {
            return;
        }
        int unlocked = Math.max(0, visit.getUnlockedLandmarkCount());
        int total = Math.max(visit.getLandmarkCount(), unlocked);
        getBinding().tvHeritageInfoProgress.setText(
                getString(R.string.heritage_info_progress_count, unlocked, total));
        int pct = total > 0 ? Math.min(100, (unlocked * 100) / total) : 0;
        getBinding().progressHeritageLandmarks.setProgress(pct);

        int collectedStamps = unlocked + 1;
        int totalStamps = total + 1;
        getBinding().tvHeritageInfoProgressHint.setText(
                getString(R.string.heritage_info_progress_hint, collectedStamps, totalStamps));
        getBinding().tvHeritageStampsHeading.setText(
                getString(R.string.heritage_info_stamps_heading, collectedStamps, totalStamps));
    }

    private void renderStamps() {
        HeritageDto heritage = viewModel.getHeritage().getValue();
        VisitDetailDto visit = viewModel.getVisit().getValue();
        List<LandmarkDto> landmarks = viewModel.getLandmarks().getValue();

        Set<String> unlockedIds = visit != null ? visit.unlockedLandmarkIds() : Collections.emptySet();
        List<HeritageStampAdapter.StampItem> items = new ArrayList<>();

        // First stamp is always the destination stamp (awarded upon unlocking the heritage).
        String destinationId = heritage != null ? heritage.getId()
                : (visit != null && visit.getDestination() != null ? visit.getDestination().getId() : null);
        String heritageLabel = heritage != null && heritage.getName() != null
                ? heritage.getName()
                : (visit != null && visit.getDestination() != null ? visit.getDestination().getName() : "");
        if (!heritageLabel.isEmpty()) {
            String heritageArt = StampArtworkResolver.forHeritage(destinationId, heritageLabel);
            items.add(new HeritageStampAdapter.StampItem(heritageLabel, heritageArt, true, unlockedIds.isEmpty()));
        }

        if (landmarks != null) {
            // Show unlocked landmark stamps first, then locked ones.
            boolean markedNewest = false;
            for (LandmarkDto lm : landmarks) {
                if (unlockedIds.contains(lm.getId())) {
                    String art = StampArtworkResolver.forLandmark(lm.getId(), lm.getName());
                    items.add(new HeritageStampAdapter.StampItem(lm.getName(), art, true, !markedNewest));
                    markedNewest = true;
                }
            }
            for (LandmarkDto lm : landmarks) {
                if (!unlockedIds.contains(lm.getId())) {
                    String art = StampArtworkResolver.forLandmark(lm.getId(), lm.getName());
                    items.add(new HeritageStampAdapter.StampItem(lm.getName(), art, false, false));
                }
            }
        }
        stampAdapter.submitList(items);
        getBinding().sectionHeritageStamps.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static String firstNonEmpty(@Nullable String first, @Nullable String second) {
        if (first != null && !first.trim().isEmpty()) {
            return first.trim();
        }
        return second == null ? "" : second.trim();
    }
}
