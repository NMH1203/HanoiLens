package vn.edu.usth.hanoilens.ui.explore;

import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.HeritageDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.databinding.FragmentHeritageExploreLandmarksBinding;
import vn.edu.usth.hanoilens.databinding.ItemVisitLandmarkBinding;
import vn.edu.usth.hanoilens.ui.ai.LandmarkInfoFragment;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.util.LandmarkPhotoResolver;
import vn.edu.usth.hanoilens.viewmodel.VisitViewModel;

/** P20, tab 4/5: 2-column landmark grid matching Figma v3 (2113:218 / Landmark card 2109:46). */
public class HeritageLandmarksFragment extends BaseFragment<FragmentHeritageExploreLandmarksBinding> {

    private final LandmarkAdapter adapter = new LandmarkAdapter();
    private List<LandmarkDto> rawLandmarks = new ArrayList<>();
    private final List<LandmarkDto> orderedLandmarks = new ArrayList<>();
    private Set<String> unlocked = new HashSet<>();
    private String destinationId = "";
    private String destinationName = "";
    @Nullable
    private String heritageCoverUrl;
    private ColorMatrixColorFilter lockedImageFilter;

    @Override
    protected FragmentHeritageExploreLandmarksBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentHeritageExploreLandmarksBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        lockedImageFilter = createLockedFilter();

        getBinding().includeLandmarksTopBar.getRoot().setNavigationOnClickListener(v -> {
            if (getParentFragment() instanceof HeritageExploreFragment) {
                ((HeritageExploreFragment) getParentFragment()).showPauseDialog();
            }
        });
        getBinding().includeLandmarksTopBar.getRoot().setTitle(
                getString(R.string.visit_flow_landmarks_topbar_title, 0, 0));

        getBinding().rvLandmarks.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        getBinding().rvLandmarks.setAdapter(adapter);

        VisitViewModel viewModel = new ViewModelProvider(requireParentFragment()).get(VisitViewModel.class);
        viewModel.getLandmarks().observe(getViewLifecycleOwner(), value -> {
            rawLandmarks = value == null ? new ArrayList<>() : value;
            render();
        });
        viewModel.getVisit().observe(getViewLifecycleOwner(), this::onVisitChanged);
        viewModel.getHeritage().observe(getViewLifecycleOwner(), this::onHeritageChanged);
    }

    private void onHeritageChanged(@Nullable HeritageDto heritage) {
        if (heritage == null) {
            return;
        }
        String url = heritage.getCoverImageUrl();
        heritageCoverUrl = (url == null || url.trim().isEmpty()) ? null : url.trim();
        if (destinationName.isEmpty() && heritage.getName() != null) {
            destinationName = heritage.getName();
        }
        render();
    }

    private void onVisitChanged(@Nullable VisitDetailDto visit) {
        if (visit == null) {
            unlocked = new HashSet<>();
        } else {
            unlocked = visit.unlockedLandmarkIds();
            if (visit.getDestination() != null) {
                destinationId = visit.getDestination().getId() == null
                        ? "" : visit.getDestination().getId();
                destinationName = visit.getDestination().getName() == null
                        ? "" : visit.getDestination().getName();
            }
        }
        render();
    }

    private void render() {
        if (getView() == null) {
            return;
        }
        orderedLandmarks.clear();
        // Unlocked landmarks first, followed by locked ones (matching Figma P20 & P18 stamp order).
        for (LandmarkDto lm : rawLandmarks) {
            if (unlocked.contains(lm.getId())) {
                orderedLandmarks.add(lm);
            }
        }
        for (LandmarkDto lm : rawLandmarks) {
            if (!unlocked.contains(lm.getId())) {
                orderedLandmarks.add(lm);
            }
        }

        int unlockedCount = 0;
        for (LandmarkDto lm : orderedLandmarks) {
            if (unlocked.contains(lm.getId())) {
                unlockedCount++;
            }
        }
        getBinding().includeLandmarksTopBar.getRoot().setTitle(
                getString(R.string.visit_flow_landmarks_topbar_title,
                        unlockedCount, orderedLandmarks.size()));
        getBinding().tvLandmarksEmpty.setVisibility(
                orderedLandmarks.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void onLandmarkClicked(@NonNull LandmarkDto landmark, boolean isUnlocked) {
        if (isUnlocked) {
            Bundle args = new Bundle();
            args.putString(LandmarkInfoFragment.ARG_LANDMARK_ID, landmark.getId());
            args.putString(LandmarkInfoFragment.ARG_DESTINATION_ID,
                    !destinationId.isEmpty() ? destinationId : landmark.getDestinationId());
            args.putString(LandmarkInfoFragment.ARG_DESTINATION_NAME, destinationName);
            NavHostFragment.findNavController(this).navigate(R.id.nav_landmark_info, args);
            return;
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.ai_locked_sheet_title, landmark.getName()))
                .setMessage(R.string.ai_locked_sheet_body)
                .setNegativeButton(R.string.visit_flow_cancel, null)
                .setPositiveButton(R.string.ai_chat_open_camera, (dialog, which) -> {
                    Fragment parent = getParentFragment();
                    if (parent instanceof HeritageExploreFragment) {
                        ((HeritageExploreFragment) parent)
                                .selectTab(HeritageExploreFragment.TAB_CAMERA);
                    }
                })
                .show();
    }

    /** Desaturates locked landmark visuals cleanly (Figma saturation=-1) without creating a border seam. */
    private static ColorMatrixColorFilter createLockedFilter() {
        ColorMatrix grayscale = new ColorMatrix();
        grayscale.setSaturation(0f);
        return new ColorMatrixColorFilter(grayscale);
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
            return new Holder(ItemVisitLandmarkBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            LandmarkDto landmark = orderedLandmarks.get(position);
            boolean isUnlocked = unlocked.contains(landmark.getId());
            ItemVisitLandmarkBinding binding = holder.item;

            binding.tvLandmarkTitle.setText(landmark.getName());

            // Always render real full-bleed photographs (never circular stamps) per Figma P20 (2113:218).
            String photoUri = LandmarkPhotoResolver.forLandmark(landmark.getId(), landmark.getName());
            if (photoUri == null) {
                photoUri = heritageCoverUrl;
            }
            binding.containerLandmarkMedia.setBackgroundColor(
                    ContextCompat.getColor(requireContext(), R.color.surface_container_high));
            binding.ivLandmarkPhoto.setScaleType(ImageView.ScaleType.CENTER_CROP);
            binding.ivLandmarkPhoto.setPadding(0, 0, 0, 0);
            if (photoUri != null) {
                Glide.with(binding.ivLandmarkPhoto)
                        .load(photoUri)
                        .placeholder(R.drawable.bg_cover_placeholder)
                        .centerCrop()
                        .into(binding.ivLandmarkPhoto);
            } else {
                binding.ivLandmarkPhoto.setImageResource(R.drawable.bg_cover_placeholder);
            }

            if (isUnlocked) {
                binding.ivLandmarkPhoto.clearColorFilter();
                binding.viewLandmarkLockedScrim.setVisibility(View.GONE);
                binding.containerLandmarkLockBadge.setVisibility(View.GONE);
                int bandBg = ContextCompat.getColor(requireContext(), R.color.secondary);
                int bandFg = ContextCompat.getColor(requireContext(), R.color.on_secondary);
                binding.layoutLandmarkBand.setBackgroundColor(bandBg);
                binding.tvLandmarkTitle.setTextColor(bandFg);
                binding.tvLandmarkState.setTextColor(bandFg);
                binding.tvLandmarkState.setText(R.string.visit_flow_landmark_unlocked_badge);
                binding.ivLandmarkStatusIcon.setImageResource(R.drawable.ic_verified);
                ImageViewCompat.setImageTintList(binding.ivLandmarkStatusIcon,
                        ContextCompat.getColorStateList(requireContext(), R.color.on_secondary));
            } else {
                binding.ivLandmarkPhoto.setColorFilter(lockedImageFilter);
                binding.viewLandmarkLockedScrim.setVisibility(View.VISIBLE);
                binding.containerLandmarkLockBadge.setVisibility(View.VISIBLE);
                int bandBg = ContextCompat.getColor(requireContext(), R.color.locked);
                int bandFg = ContextCompat.getColor(requireContext(), R.color.on_scrim);
                binding.layoutLandmarkBand.setBackgroundColor(bandBg);
                binding.tvLandmarkTitle.setTextColor(bandFg);
                binding.tvLandmarkState.setTextColor(bandFg);
                binding.tvLandmarkState.setText(R.string.visit_flow_landmark_locked_badge);
                binding.ivLandmarkStatusIcon.setImageResource(R.drawable.ic_lock);
                ImageViewCompat.setImageTintList(binding.ivLandmarkStatusIcon,
                        ContextCompat.getColorStateList(requireContext(), R.color.on_scrim));
            }

            binding.getRoot().setOnClickListener(
                    v -> onLandmarkClicked(landmark, isUnlocked));
        }

        @Override
        public int getItemCount() {
            return orderedLandmarks.size();
        }
    }
}
