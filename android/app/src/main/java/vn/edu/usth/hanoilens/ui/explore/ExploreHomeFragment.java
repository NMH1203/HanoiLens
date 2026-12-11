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
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.databinding.FragmentExploreHomeBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.ExploreViewModel;

/** P06 Explore Hanoi (home): search entry, featured heritages, "Xem tất cả". */
public class ExploreHomeFragment extends BaseFragment<FragmentExploreHomeBinding> {

    /** Home shows a short featured list; the full catalogue is the heritage list (P08). */
    private static final int HOME_ITEM_LIMIT = 6;

    private ExploreViewModel viewModel;
    private DestinationAdapter adapter;
    private boolean hasCachedItems = false;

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

        getBinding().cardExploreSearch.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.action_explore_to_search));
        getBinding().btnExploreViewAll.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.action_explore_to_heritage_list));
        getBinding().btnExploreRetry.setOnClickListener(v -> viewModel.refreshDestinations());

        TrackingBannerController.bind(this, getBinding().includeExploreTracking, null);

        setupObservers();

        // Trigger initial refresh from network to populate local Room cache
        viewModel.refreshDestinations();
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

    /** Full-block error only when there is nothing cached to show; otherwise the cached list stays usable. */
    private void updateErrorBlock() {
        if (getView() == null) return;
        CharSequence error = getBinding().tvExploreError.getText();
        boolean hasError = error != null && error.length() > 0;
        boolean loading = Boolean.TRUE.equals(viewModel.getIsLoading().getValue());
        getBinding().layoutExploreError.setVisibility(hasError && !hasCachedItems && !loading ? View.VISIBLE : View.GONE);
    }
}
