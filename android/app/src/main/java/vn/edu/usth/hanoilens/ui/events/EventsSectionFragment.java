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
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.EventDto;
import vn.edu.usth.hanoilens.databinding.FragmentEventsSectionBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.EventsViewModel;

/**
 * "Sự kiện sắp diễn ra" strip for Explore Hanoi (P06): up to five cards and "Xem tất cả" (-> P12). It hides itself
 * when there is nothing to show or the request fails, so it never adds an error to the home screen.
 * Embed it with a FragmentContainerView whose android:name is this class.
 */
public class EventsSectionFragment extends BaseFragment<FragmentEventsSectionBinding> {

    private static final int MAX_CARDS = 5;

    @Override
    protected FragmentEventsSectionBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentEventsSectionBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        EventsViewModel viewModel = new ViewModelProvider(this).get(EventsViewModel.class);
        int cardWidth = (int) (getResources().getDisplayMetrics().density * 280);
        final EventAdapter adapter = new EventAdapter(event -> {
            Bundle args = new Bundle();
            args.putString(EventDetailFragment.ARG_EVENT_ID, event.getId());
            NavHostFragment.findNavController(this).navigate(R.id.nav_event_detail, args);
        }, cardWidth);
        getBinding().rvEventsSection.setLayoutManager(
                new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        getBinding().rvEventsSection.setAdapter(adapter);
        getBinding().tvEventsSeeAll.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_events));

        viewModel.getEvents().observe(getViewLifecycleOwner(), events -> {
            List<EventDto> top = events.size() > MAX_CARDS ? events.subList(0, MAX_CARDS) : events;
            adapter.submit(top);
            getBinding().getRoot().setVisibility(top.isEmpty() ? View.GONE : View.VISIBLE);
        });
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
            if (error != null && !error.isEmpty()) {
                getBinding().getRoot().setVisibility(View.GONE);
            }
        });
        viewModel.loadIfNeeded();
    }
}
