package vn.edu.usth.hanoilens.ui.events;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.EventDto;
import vn.edu.usth.hanoilens.databinding.FragmentEventFeedBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.EventsViewModel;

/** P12 Sự kiện (Figma v3 2118:1096): root bar, phase filter chips, ongoing events first. Card -> P13. */
public class EventFeedFragment extends BaseFragment<FragmentEventFeedBinding> {

    private EventsViewModel viewModel;
    private EventAdapter adapter;
    private int selectedFilterId = R.id.chip_events_all;

    @Override
    protected FragmentEventFeedBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentEventFeedBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(EventsViewModel.class);

        adapter = new EventAdapter(event -> {
            Bundle args = new Bundle();
            args.putString(EventDetailFragment.ARG_EVENT_ID, event.getId());
            NavHostFragment.findNavController(this).navigate(R.id.nav_event_detail, args);
        }, 0);
        getBinding().rvEvents.setLayoutManager(new LinearLayoutManager(requireContext()));
        getBinding().rvEvents.setAdapter(adapter);
        getBinding().rvEvents.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy > 0 && !rv.canScrollVertically(1)) {
                    viewModel.loadMore();
                }
            }
        });
        getBinding().btnEventsRetry.setOnClickListener(v -> viewModel.refresh());

        syncChipIcons();
        getBinding().chipGroupEventsFilter.setOnCheckedStateChangeListener((group, checkedIds) -> {
            selectedFilterId = checkedIds.isEmpty() ? R.id.chip_events_all : checkedIds.get(0);
            syncChipIcons();
            render();
        });

        viewModel.getEvents().observe(getViewLifecycleOwner(), events -> render());
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading -> {
            getBinding().progressEvents.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE);
            render();
        });
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
            getBinding().tvEventsError.setText(error);
            render();
        });
        viewModel.loadIfNeeded();
    }

    private void syncChipIcons() {
        com.google.android.material.chip.ChipGroup group = getBinding().chipGroupEventsFilter;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof com.google.android.material.chip.Chip) {
                com.google.android.material.chip.Chip chip = (com.google.android.material.chip.Chip) child;
                chip.setChipIconVisible(!chip.isChecked());
            }
        }
    }

    private List<EventDto> applyFilter(@Nullable List<EventDto> source) {
        List<EventDto> result = new ArrayList<>();
        if (source == null) {
            return result;
        }
        for (EventDto e : source) {
            if (selectedFilterId == R.id.chip_events_ongoing) {
                if (EventDto.ONGOING.equals(e.getStatus())) {
                    result.add(e);
                }
            } else if (selectedFilterId == R.id.chip_events_scheduled) {
                if (EventDto.SCHEDULED.equals(e.getStatus())) {
                    result.add(e);
                }
            } else {
                result.add(e);
            }
        }
        return result;
    }

    private void render() {
        if (getView() == null) {
            return;
        }
        List<EventDto> filtered = applyFilter(viewModel.getEvents().getValue());
        adapter.submit(filtered);
        boolean hasItems = !filtered.isEmpty();
        boolean loading = Boolean.TRUE.equals(viewModel.getIsLoading().getValue());
        boolean error = viewModel.getErrorMessage().getValue() != null
                && !viewModel.getErrorMessage().getValue().isEmpty();
        getBinding().groupEventsError.setVisibility(error ? View.VISIBLE : View.GONE);
        getBinding().tvEventsEmpty.setText(selectedFilterId == R.id.chip_events_all
                ? R.string.evt_empty : R.string.evt_filter_empty);
        getBinding().tvEventsEmpty.setVisibility(!hasItems && !loading && !error ? View.VISIBLE : View.GONE);
    }
}
