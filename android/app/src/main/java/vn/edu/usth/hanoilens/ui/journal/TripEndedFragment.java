package vn.edu.usth.hanoilens.ui.journal;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.FragmentTripEndedBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.TripDetailViewModel;

/** P31 Chuyến đã kết thúc: a short summary after "Kết thúc", with a way to the Journal or back home. */
public class TripEndedFragment extends BaseFragment<FragmentTripEndedBinding> {

    public static final String ARG_VISIT_ID = "visitId";

    @Override
    protected FragmentTripEndedBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentTripEndedBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        String visitId = getArguments() == null ? null : getArguments().getString(ARG_VISIT_ID);
        TripDetailViewModel viewModel = new ViewModelProvider(this).get(TripDetailViewModel.class);

        getBinding().btnEndedJournal.setOnClickListener(v -> NavHostFragment.findNavController(this)
                .navigate(R.id.nav_album));
        getBinding().btnEndedHome.setOnClickListener(v -> goHome());
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),
                new OnBackPressedCallback(true) {
                    @Override
                    public void handleOnBackPressed() {
                        goHome();                               // the trip is over: back never returns to it
                    }
                });

        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading ->
                getBinding().progressEnded.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE));
        viewModel.getVisit().observe(getViewLifecycleOwner(), visit -> {
            if (visit != null) {
                getBinding().tvEndedSummary.setText(getString(R.string.jr_ended_summary,
                        JournalFormat.heritageName(requireContext(), visit), visit.getUnlockedLandmarkCount()));
            }
        });
        if (visitId != null) {
            viewModel.load(visitId);
        }
    }

    private void goHome() {
        NavHostFragment.findNavController(this).popBackStack(R.id.nav_explore, false);
    }
}
