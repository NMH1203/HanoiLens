package vn.edu.usth.hanoilens.ui.journal;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.GridLayoutManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.FragmentStampCollectionBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.StampCollectionViewModel;

/** P15/P28 Bộ sưu tập tem: every heritage with its heritage stamp and landmark stamps, collected or still to find. */
public class StampCollectionFragment extends BaseFragment<FragmentStampCollectionBinding> {

    private StampCollectionViewModel viewModel;
    private StampAdapter adapter;

    @Override
    protected FragmentStampCollectionBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentStampCollectionBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(StampCollectionViewModel.class);
        adapter = new StampAdapter(this::showStampInfo);

        GridLayoutManager layout = new GridLayoutManager(requireContext(), StampAdapter.SPAN_COUNT);
        layout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return adapter.isHeader(position) ? StampAdapter.SPAN_COUNT : 1;
            }
        });
        getBinding().rvStamps.setLayoutManager(layout);
        getBinding().rvStamps.setAdapter(adapter);
        getBinding().btnStampsBack.setOnClickListener(v -> NavHostFragment.findNavController(this).popBackStack());
        getBinding().btnStampsRetry.setOnClickListener(v -> viewModel.load());

        viewModel.getGroups().observe(getViewLifecycleOwner(), groups -> {
            adapter.submit(requireContext(), groups, viewModel.getLandmarkNames().getValue());
            int[] totals = viewModel.totals();
            getBinding().tvStampsTotal.setText(groups.isEmpty()
                    ? getString(R.string.jr_stamps_empty) : getString(R.string.jr_stamps_total, totals[0], totals[1]));
        });
        viewModel.getLandmarkNames().observe(getViewLifecycleOwner(), names -> {
            if (viewModel.getGroups().getValue() != null) {
                adapter.submit(requireContext(), viewModel.getGroups().getValue(), names);
            }
        });
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading ->
                getBinding().progressStamps.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE));
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
            boolean has = error != null && !error.isEmpty();
            getBinding().tvStampsError.setText(error);
            getBinding().groupStampsError.setVisibility(has ? View.VISIBLE : View.GONE);
        });
        viewModel.load();
    }

    /** A collected stamp says when it was earned; a missing one says where and how to get it (P15 bottom sheet). */
    private void showStampInfo(StampAdapter.Row row) {
        String message;
        if (row.stamp.isCollected()) {
            message = getString(R.string.jr_stamp_collected_on, JournalFormat.date(row.stamp.getCollectedAt()));
        } else if (row.heritage) {
            message = getString(R.string.jr_stamp_hint_heritage, row.destinationName);
        } else {
            message = getString(R.string.jr_stamp_hint_landmark, row.destinationName, row.label);
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(row.label)
                .setMessage(message)
                .setPositiveButton(R.string.jr_ok, null)
                .show();
    }
}
