package vn.edu.usth.hanoilens.ui.events;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.FragmentEventMemoryBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.EventsViewModel;

/**
 * P14 Trang kỷ niệm sự kiện: header of the event, "Chụp ảnh" and the note that photos go to the journal.
 * The photo grid and the camera context arrive with the camera and photo tasks (T25, T47): until then the grid shows
 * its empty state and "Chụp ảnh" opens the camera tab.
 */
public class EventMemoryFragment extends BaseFragment<FragmentEventMemoryBinding> {

    @Override
    protected FragmentEventMemoryBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentEventMemoryBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        EventsViewModel viewModel = new ViewModelProvider(this).get(EventsViewModel.class);
        String eventId = getArguments() == null ? null : getArguments().getString(EventDetailFragment.ARG_EVENT_ID);
        if (eventId == null) {
            NavHostFragment.findNavController(this).popBackStack();
            return;
        }
        getBinding().btnMemoryBack.setOnClickListener(v -> NavHostFragment.findNavController(this).popBackStack());
        getBinding().btnMemoryCapture.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_camera));

        viewModel.getEvent().observe(getViewLifecycleOwner(), event -> {
            if (event == null) {
                return;
            }
            getBinding().tvMemoryTitle.setText(event.getTitle());
            getBinding().tvMemoryWhen.setText(EventFormat.when(event));
            getBinding().tvMemoryVenue.setText(EventFormat.venueLine(requireContext(), event));
            // F8: an ended event cannot get new memories.
            getBinding().btnMemoryCapture.setEnabled(!event.isEnded());
            getBinding().tvMemoryEnded.setVisibility(event.isEnded() ? View.VISIBLE : View.GONE);
        });
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
            getBinding().tvMemoryError.setText(error);
            getBinding().tvMemoryError.setVisibility(error == null || error.isEmpty() ? View.GONE : View.VISIBLE);
        });
        if (viewModel.getEvent().getValue() == null) {
            viewModel.loadEvent(eventId);
        }
    }
}
