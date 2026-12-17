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
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.FragmentEventFeedBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.EventsViewModel;

/** P12 Sự kiện: one list, ongoing events first, phase label on every card. Card -> P13. */
public class EventFeedFragment extends BaseFragment<FragmentEventFeedBinding> {

    private EventsViewModel viewModel;

    @Override
    protected FragmentEventFeedBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentEventFeedBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(EventsViewModel.class);

        final EventAdapter adapter = new EventAdapter(event -> {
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
                    viewModel.loadMore();                         // reached the end: next page, if any
                }
            }
        });
        getBinding().btnEventsRetry.setOnClickListener(v -> viewModel.refresh());

        viewModel.getEvents().observe(getViewLifecycleOwner(), events -> {
            adapter.submit(events);
            render();
        });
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

    /** L2 loading, L5 empty, E3 error with retry; the list stays visible when a later page fails. */
    private void render() {
        if (getView() == null) {
            return;
        }
        boolean hasItems = viewModel.getEvents().getValue() != null && !viewModel.getEvents().getValue().isEmpty();
        boolean loading = Boolean.TRUE.equals(viewModel.getIsLoading().getValue());
        boolean error = viewModel.getErrorMessage().getValue() != null
                && !viewModel.getErrorMessage().getValue().isEmpty();
        getBinding().groupEventsError.setVisibility(error ? View.VISIBLE : View.GONE);
        getBinding().tvEventsEmpty.setVisibility(!hasItems && !loading && !error ? View.VISIBLE : View.GONE);
    }
}
