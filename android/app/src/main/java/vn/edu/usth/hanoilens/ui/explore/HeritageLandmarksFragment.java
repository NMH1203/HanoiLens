package vn.edu.usth.hanoilens.ui.explore;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.databinding.FragmentHeritageExploreLandmarksBinding;
import vn.edu.usth.hanoilens.databinding.ItemVisitLandmarkBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.VisitViewModel;

/** P20, tab 4/5: landmark cards, locked until the landmark is recognised on a photo (T20 unlock). */
public class HeritageLandmarksFragment extends BaseFragment<FragmentHeritageExploreLandmarksBinding> {

    private final LandmarkAdapter adapter = new LandmarkAdapter();
    private List<LandmarkDto> landmarks = new ArrayList<>();
    private Set<String> unlocked = new HashSet<>();

    @Override
    protected FragmentHeritageExploreLandmarksBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentHeritageExploreLandmarksBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        getBinding().rvLandmarks.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        getBinding().rvLandmarks.setAdapter(adapter);

        VisitViewModel viewModel = new ViewModelProvider(requireParentFragment()).get(VisitViewModel.class);
        viewModel.getLandmarks().observe(getViewLifecycleOwner(), value -> {
            landmarks = value == null ? new ArrayList<>() : value;
            render();
        });
        viewModel.getVisit().observe(getViewLifecycleOwner(), visit -> {
            unlocked = visit == null ? new HashSet<>() : visit.unlockedLandmarkIds();
            render();
        });
    }

    private void render() {
        if (getView() == null) {
            return;
        }
        getBinding().tvLandmarksProgress.setText(getString(R.string.visit_flow_unlocked_progress,
                unlocked.size(), landmarks.size()));
        getBinding().tvLandmarksEmpty.setVisibility(landmarks.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private class LandmarkAdapter extends RecyclerView.Adapter<LandmarkAdapter.Holder> {

        class Holder extends RecyclerView.ViewHolder {
            final ItemVisitLandmarkBinding item;

            Holder(ItemVisitLandmarkBinding item) {
                super(item.getRoot());
                this.item = item;
            }
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(ItemVisitLandmarkBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            LandmarkDto landmark = landmarks.get(position);
            boolean isUnlocked = unlocked.contains(landmark.getId());
            holder.item.tvLandmarkTitle.setText(landmark.getName());
            TextView state = holder.item.tvLandmarkState;
            state.setText(isUnlocked ? R.string.visit_flow_landmark_unlocked : R.string.visit_flow_landmark_locked);
            state.setTextColor(requireContext().getColor(isUnlocked ? R.color.success : R.color.locked));
            holder.item.getRoot().setAlpha(isUnlocked ? 1f : 0.7f);
        }

        @Override
        public int getItemCount() {
            return landmarks.size();
        }
    }
}
