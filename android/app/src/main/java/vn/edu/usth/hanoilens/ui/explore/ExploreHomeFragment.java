package vn.edu.usth.hanoilens.ui.explore;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import com.bumptech.glide.Glide;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.databinding.FragmentExploreHomeBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.ExploreViewModel;

/** P06 Explore Hanoi (home): top bar, search, resume card, filter chips, heritage list, upcoming events. */
public class ExploreHomeFragment extends BaseFragment<FragmentExploreHomeBinding> {

    /** Home shows a short featured list; the full catalogue is the heritage list (P08). */
    private static final int HOME_ITEM_LIMIT = 6;

    private ExploreViewModel viewModel;
    private DestinationAdapter adapter;
    private boolean hasCachedItems = false;
    private boolean updatingFilterChip = false;

    @Override
    protected FragmentExploreHomeBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentExploreHomeBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(ExploreViewModel.class);

        adapter = new DestinationAdapter(this::openPreview);
        getBinding().rvExploreDestinations.setLayoutManager(new LinearLayoutManager(requireContext()));
        getBinding().rvExploreDestinations.setAdapter(adapter);

        getBinding().btnExploreAccount.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_profile));
        getBinding().cardExploreSearch.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.action_explore_to_search));
        getBinding().btnExploreViewAll.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.action_explore_to_heritage_list));
        getBinding().btnExploreRetry.setOnClickListener(v -> viewModel.refreshDestinations());

        // "Tiếp tục chuyến đi" -> P18. HeritageExploreFragment resumes a PAUSED visit by itself.
        getBinding().cardExploreResume.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_heritage_explore));

        setupFilterChips();
        TrackingBannerController.bind(this, getBinding().includeExploreTracking, null);
        setupObservers();

        // Trigger initial refresh from network to populate local Room cache
        viewModel.refreshDestinations();
    }

    @Override
    public void onResume() {
        super.onResume();
        // Coming back from P18 (pause / finish) must update the card, so ask again every time the home is shown.
        viewModel.refreshOpenVisit();
    }

    private void setupFilterChips() {
        syncFilterChipIcons();
        getBinding().chipsExploreFilter.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (updatingFilterChip || checkedIds.isEmpty()) {
                return;
            }
            int checkedId = checkedIds.get(0);
            if (checkedId == R.id.chip_explore_nearby) {
                // Reset to "Tất cả" before opening Map so returning to Home shows the full feed cleanly.
                updatingFilterChip = true;
                group.check(R.id.chip_explore_all);
                updatingFilterChip = false;
                syncFilterChipIcons();
                applySectionFilter(R.id.chip_explore_all);
                NavHostFragment.findNavController(this).navigate(R.id.nav_map);
                return;
            }
            syncFilterChipIcons();
            applySectionFilter(checkedId);
        });
    }

    /** Hides the tune icon when checked so checkedIcon (ic_check) never overlaps chipIcon (ic_tune). */
    private void syncFilterChipIcons() {
        com.google.android.material.chip.ChipGroup group = getBinding().chipsExploreFilter;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof com.google.android.material.chip.Chip) {
                com.google.android.material.chip.Chip chip = (com.google.android.material.chip.Chip) child;
                chip.setChipIconVisible(!chip.isChecked());
            }
        }
    }

    private void applySectionFilter(int checkedChipId) {
        boolean showHeritage = checkedChipId == R.id.chip_explore_all || checkedChipId == R.id.chip_explore_heritage;
        boolean showEvents = checkedChipId == R.id.chip_explore_all || checkedChipId == R.id.chip_explore_events;
        getBinding().layoutExploreHeritageSection.setVisibility(showHeritage ? View.VISIBLE : View.GONE);
        getBinding().containerEventsSection.setVisibility(showEvents ? View.VISIBLE : View.GONE);
    }

    private void openPreview(@NonNull DestinationEntity destination) {
        Bundle args = new Bundle();
        args.putString(HeritagePreviewFragment.ARG_DESTINATION_ID, destination.getId());
        NavHostFragment.findNavController(this).navigate(R.id.action_explore_to_heritage_preview, args);
    }

    private void setupObservers() {
        // Observe offline cache from Room
        viewModel.getDestinations().observe(getViewLifecycleOwner(), destinations -> {
            List<DestinationEntity> shown = destinations == null ? java.util.Collections.emptyList()
                    : destinations.subList(0, Math.min(destinations.size(), HOME_ITEM_LIMIT));
            hasCachedItems = !shown.isEmpty();
            adapter.submitList(shown);
            updateErrorBlock();
        });

        // "Tiếp tục chuyến đi" card: visible only while the user has an ACTIVE or PAUSED visit
        viewModel.getOpenVisit().observe(getViewLifecycleOwner(), this::bindResumeCard);
        viewModel.getOpenVisitHeritage().observe(getViewLifecycleOwner(), heritage -> {
            Glide.with(getBinding().ivExploreResumeCover)
                    .load(heritage == null ? null : heritage.getCoverImageUrl())
                    .centerCrop()
                    .into(getBinding().ivExploreResumeCover);
        });

        // Observe network loading state
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), isLoading -> {
            getBinding().progressExploreLoading.setVisibility(
                    Boolean.TRUE.equals(isLoading) && !hasCachedItems ? View.VISIBLE : View.GONE);
            updateErrorBlock();
        });

        // Observe error state
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
            getBinding().tvExploreError.setText(error);
            updateErrorBlock();
        });
    }

    private void bindResumeCard(@Nullable VisitDto visit) {
        if (getView() == null) return;
        if (visit == null || visit.getDestination() == null) {
            getBinding().cardExploreResume.setVisibility(View.GONE);
            return;
        }
        String name = visit.getDestination().getName() == null ? "" : visit.getDestination().getName();
        getBinding().tvExploreResumeProgress.setText(getString(R.string.explore_resume_progress,
                name, visit.getUnlockedLandmarkCount(), visit.getLandmarkCount()));
        getBinding().cardExploreResume.setContentDescription(getString(R.string.explore_resume_description, name));
        getBinding().cardExploreResume.setVisibility(View.VISIBLE);
    }

    /** Full-block error only when there is nothing cached to show; otherwise the cached list stays usable. */
    private void updateErrorBlock() {
        if (getView() == null) return;
        CharSequence error = getBinding().tvExploreError.getText();
        boolean hasError = error != null && error.length() > 0;
        boolean loading = Boolean.TRUE.equals(viewModel.getIsLoading().getValue());
        getBinding().layoutExploreError.setVisibility(hasError && !hasCachedItems && !loading ? View.VISIBLE : View.GONE);
    }
}
