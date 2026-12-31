package vn.edu.usth.hanoilens.ui.journal;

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
import vn.edu.usth.hanoilens.databinding.FragmentTravelJournalBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.JournalViewModel;

/**
 * P32 Nhật ký: the user's trips, newest first, an entry to the stamp collection, and (when the album backend has any)
 * a strip of albums. A trip opens its detail page (P33).
 */
public class TravelJournalFragment extends BaseFragment<FragmentTravelJournalBinding> {

    private JournalViewModel viewModel;

    @Override
    protected FragmentTravelJournalBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentTravelJournalBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(JournalViewModel.class);

        final TripAdapter trips = new TripAdapter(visit -> {
            Bundle args = new Bundle();
            args.putString(TripDetailFragment.ARG_VISIT_ID, visit.getId());
            NavHostFragment.findNavController(this).navigate(R.id.nav_trip_detail, args);
        });
        getBinding().rvJournalTrips.setLayoutManager(new LinearLayoutManager(requireContext()));
        getBinding().rvJournalTrips.setAdapter(trips);
        getBinding().rvJournalTrips.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy > 0 && !rv.canScrollVertically(1)) {
                    viewModel.loadMore();
                }
            }
        });

        final AlbumAdapter albums = new AlbumAdapter();
        getBinding().rvJournalAlbums.setLayoutManager(
                new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        getBinding().rvJournalAlbums.setAdapter(albums);

        getBinding().btnJournalStamps.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_stamp_collection));
        getBinding().btnJournalRetry.setOnClickListener(v -> viewModel.refresh());

        viewModel.getTrips().observe(getViewLifecycleOwner(), list -> {
            trips.submit(list);
            render();
        });
        viewModel.getAlbums().observe(getViewLifecycleOwner(), list -> {
            albums.submit(list);
            getBinding().groupJournalAlbums.setVisibility(list.isEmpty() ? View.GONE : View.VISIBLE);
        });
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading -> {
            getBinding().progressJournal.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE);
            render();
        });
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
            getBinding().tvJournalError.setText(error);
            render();
        });
        viewModel.loadIfNeeded();
    }

    /** L2 loading, L5 empty, E3 error with retry. The list stays when only a later page fails. */
    private void render() {
        if (getView() == null) {
            return;
        }
        boolean hasTrips = viewModel.getTrips().getValue() != null && !viewModel.getTrips().getValue().isEmpty();
        boolean loading = Boolean.TRUE.equals(viewModel.getIsLoading().getValue());
        String message = viewModel.getErrorMessage().getValue();
        boolean error = message != null && !message.isEmpty();
        getBinding().groupJournalError.setVisibility(error ? View.VISIBLE : View.GONE);
        getBinding().tvJournalEmpty.setVisibility(!hasTrips && !loading && !error ? View.VISIBLE : View.GONE);
    }
}
