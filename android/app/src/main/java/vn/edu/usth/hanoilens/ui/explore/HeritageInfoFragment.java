package vn.edu.usth.hanoilens.ui.explore;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.FragmentHeritageExploreInfoBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.VisitViewModel;

/** P18, tab 1/5: heritage content and unlock progress. */
public class HeritageInfoFragment extends BaseFragment<FragmentHeritageExploreInfoBinding> {

    @Override
    protected FragmentHeritageExploreInfoBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentHeritageExploreInfoBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        VisitViewModel viewModel = new ViewModelProvider(requireParentFragment()).get(VisitViewModel.class);

        viewModel.getHeritage().observe(getViewLifecycleOwner(), heritage -> {
            if (heritage == null) {
                return;
            }
            getBinding().tvHeritageInfoTitle.setText(heritage.getName());
            getBinding().tvHeritageInfoSummary.setText(heritage.getSummary());
            getBinding().tvHeritageInfoDescription.setText(heritage.getDescription());
        });
        viewModel.getVisit().observe(getViewLifecycleOwner(), visit -> {
            if (visit == null) {
                return;
            }
            int total = Math.max(visit.getLandmarkCount(), visit.getUnlockedLandmarkCount());
            getBinding().tvHeritageInfoProgress.setText(getString(R.string.visit_flow_unlocked_progress,
                    visit.getUnlockedLandmarkCount(), total));
        });
    }
}
