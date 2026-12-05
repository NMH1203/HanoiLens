package vn.edu.usth.hanoilens.ui.explore;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.snackbar.Snackbar;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.databinding.FragmentHeritageListBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.HeritageListViewModel;

/** P08 Heritage list: every published heritage, filtered by area, loaded page by page (cursor). */
public class HeritageListFragment extends BaseFragment<FragmentHeritageListBinding> {

    /** Start loading the next page when this many items are left below the visible ones. */
    private static final int LOAD_MORE_THRESHOLD = 3;

    private HeritageListViewModel viewModel;
    private DestinationAdapter adapter;
    private ListEndAdapter endAdapter;
    private boolean bindingChips = false;

    @Override
    protected FragmentHeritageListBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentHeritageListBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(HeritageListViewModel.class);

        getBinding().includeListTopBar.getRoot().setTitle(R.string.list_title);
        getBinding().includeListTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        adapter = new DestinationAdapter(destination -> {
            Bundle args = new Bundle();
            args.putString(HeritagePreviewFragment.ARG_DESTINATION_ID, destination.getId());
            NavHostFragment.findNavController(this).navigate(R.id.action_heritage_list_to_heritage_preview, args);
        });
        LinearLayoutManager layoutManager = new LinearLayoutManager(requireContext());
        getBinding().rvListDestinations.setLayoutManager(layoutManager);
        endAdapter = new ListEndAdapter();
        getBinding().rvListDestinations.setAdapter(new ConcatAdapter(adapter, endAdapter));
        getBinding().rvListDestinations.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (dy <= 0) return;
                int last = layoutManager.findLastVisibleItemPosition();
                if (last >= adapter.getItemCount() - LOAD_MORE_THRESHOLD) {
                    viewModel.loadMore();
                }
            }
        });

        selectChipForArea(viewModel.getArea());
        getBinding().chipsListArea.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (bindingChips || checkedIds.isEmpty()) return;
            viewModel.setArea(areaForChip(checkedIds.get(0)));
        });

        setupObservers();
    }

    @Nullable
    private String areaForChip(int chipId) {
        if (chipId == R.id.chip_list_area_central) return "CENTRAL";
        if (chipId == R.id.chip_list_area_west) return "WEST";
        if (chipId == R.id.chip_list_area_north) return "NORTH";
        if (chipId == R.id.chip_list_area_outskirts) return "OUTSKIRTS";
        return null;
    }

    private void selectChipForArea(@Nullable String area) {
        int chipId = R.id.chip_list_area_all;
        if ("CENTRAL".equals(area)) chipId = R.id.chip_list_area_central;
        else if ("WEST".equals(area)) chipId = R.id.chip_list_area_west;
        else if ("NORTH".equals(area)) chipId = R.id.chip_list_area_north;
        else if ("OUTSKIRTS".equals(area)) chipId = R.id.chip_list_area_outskirts;
        bindingChips = true;
        getBinding().chipsListArea.check(chipId);
        bindingChips = false;
    }

    private void setupObservers() {
        viewModel.getItems().observe(getViewLifecycleOwner(), items -> {
            adapter.submitList(items);
            renderState();
        });
        viewModel.getHasMore().observe(getViewLifecycleOwner(), more -> renderState());
        viewModel.getLoaded().observe(getViewLifecycleOwner(), loaded -> renderState());
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> renderState());
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading -> {
            getBinding().progressListLoading.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE);
            renderState();
        });
        viewModel.getFromCache().observe(getViewLifecycleOwner(), cached ->
                getBinding().tvListOffline.setVisibility(Boolean.TRUE.equals(cached) ? View.VISIBLE : View.GONE));
        viewModel.getLoadMoreFailed().observe(getViewLifecycleOwner(), failed -> {
            if (Boolean.TRUE.equals(failed)) {
                Snackbar.make(getBinding().getRoot(), R.string.list_load_more_error, Snackbar.LENGTH_INDEFINITE)
                        .setAction(R.string.action_retry, v -> viewModel.loadMore())
                        .show();
            }
        });
    }

    /** Empty (E1) and error states, plus the "Bạn đã xem hết" footer (L6). */
    private void renderState() {
        if (getView() == null) return;
        boolean loading = Boolean.TRUE.equals(viewModel.getIsLoading().getValue());
        boolean loaded = Boolean.TRUE.equals(viewModel.getLoaded().getValue());
        List<DestinationEntity> items = viewModel.getItems().getValue();
        boolean hasItems = items != null && !items.isEmpty();
        String error = viewModel.getErrorMessage().getValue();
        boolean hasError = error != null && !error.isEmpty();

        boolean more = Boolean.TRUE.equals(viewModel.getHasMore().getValue());
        endAdapter.setVisible(loaded && !loading && hasItems && !more);

        if (loading || !loaded || hasItems) {
            getBinding().layoutListState.setVisibility(View.GONE);
            return;
        }
        getBinding().layoutListState.setVisibility(View.VISIBLE);
        if (hasError) {
            getBinding().tvListStateTitle.setText(R.string.list_error_title);
            getBinding().tvListStateBody.setText(R.string.list_error_body);
            getBinding().btnListStateAction.setText(R.string.action_retry);
            getBinding().btnListStateAction.setOnClickListener(v -> viewModel.reload());
        } else {
            getBinding().tvListStateTitle.setText(R.string.list_empty_title);
            getBinding().tvListStateBody.setText(R.string.list_empty_body);
            getBinding().btnListStateAction.setText(R.string.list_clear_filter);
            getBinding().btnListStateAction.setOnClickListener(v -> {
                selectChipForArea(null);
                viewModel.setArea(null);
            });
        }
    }
}
