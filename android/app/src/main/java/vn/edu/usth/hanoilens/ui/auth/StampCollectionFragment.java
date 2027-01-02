package vn.edu.usth.hanoilens.ui.auth;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.repository.AuthRepository;
import vn.edu.usth.hanoilens.databinding.FragmentStampCollectionBinding;
import vn.edu.usth.hanoilens.databinding.ItemStampCollectionGroupBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.explore.HeritageStampAdapter;
import vn.edu.usth.hanoilens.util.StampArtworkResolver;

/**
 * P15 Stamp Collection screen (Figma v3 2118:1269):
 * 3 warm amber stat cards (stamps, heritages, landmarks) + per-destination 3-column stamp grids
 * showing collected stamps in bright gold frames and locked stamps as faded circular stamps behind a padlock.
 */
public class StampCollectionFragment extends BaseFragment<FragmentStampCollectionBinding> {

    private AuthRepository authRepository;
    private GroupAdapter groupAdapter;

    @Override
    protected FragmentStampCollectionBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentStampCollectionBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        authRepository = new AuthRepository(requireContext());

        getBinding().includeStampsTopBar.getRoot().setTitle(R.string.profile_menu_stamps);
        getBinding().includeStampsTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        groupAdapter = new GroupAdapter();
        getBinding().rvStampGroups.setLayoutManager(new LinearLayoutManager(requireContext()));
        getBinding().rvStampGroups.setAdapter(groupAdapter);

        loadStamps();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (authRepository != null) {
            loadStamps();
        }
    }

    private void loadStamps() {
        if (!authRepository.hasSession()) {
            bindGroups(Collections.emptyList());
            return;
        }
        getBinding().progressStampsLoading.setVisibility(View.VISIBLE);
        authRepository.fetchStampCollection(new AuthRepository.CallbackResult<List<AuthRepository.StampGroup>>() {
            @Override
            public void onSuccess(@Nullable List<AuthRepository.StampGroup> groups) {
                if (getView() == null) return;
                getBinding().progressStampsLoading.setVisibility(View.GONE);
                bindGroups(groups == null ? Collections.emptyList() : groups);
            }

            @Override
            public void onError(@NonNull AuthRepository.AuthError error) {
                if (getView() == null) return;
                getBinding().progressStampsLoading.setVisibility(View.GONE);
                bindGroups(Collections.emptyList());
            }
        });
    }

    private void bindGroups(@NonNull List<AuthRepository.StampGroup> rawGroups) {
        int collectedHeritages = 0;
        int collectedLandmarks = 0;
        List<AuthRepository.StampGroup> unlockedGroups = new ArrayList<>();
        for (AuthRepository.StampGroup g : rawGroups) {
            if (g.heritageStamp != null && g.heritageStamp.collected) {
                collectedHeritages++;
            }
            for (AuthRepository.StampEntry lm : g.landmarkStamps) {
                if (lm.collected) {
                    collectedLandmarks++;
                }
            }
            // Only display destinations that the user has actually unlocked (hide locked 0/Y heritages).
            if (g.collectedCount() > 0) {
                unlockedGroups.add(g);
            }
        }
        int totalCollected = collectedHeritages + collectedLandmarks;
        getBinding().tvStampsStatTotal.setText(String.valueOf(totalCollected));
        getBinding().tvStampsStatHeritages.setText(String.valueOf(collectedHeritages));
        getBinding().tvStampsStatLandmarks.setText(String.valueOf(collectedLandmarks));

        Collections.sort(unlockedGroups, (a, b) -> {
            int ca = a.collectedCount();
            int cb = b.collectedCount();
            if (ca != cb) return Integer.compare(cb, ca);
            boolean da = StampArtworkResolver.hasDesignedArtwork(a.destinationId);
            boolean db = StampArtworkResolver.hasDesignedArtwork(b.destinationId);
            if (da != db) return da ? -1 : 1;
            return Integer.compare(b.totalCount(), a.totalCount());
        });

        List<GroupSection> sections = new ArrayList<>(unlockedGroups.size());
        for (AuthRepository.StampGroup group : unlockedGroups) {
            String title = getString(
                    R.string.stamps_group_heading,
                    group.destinationName,
                    group.collectedCount(),
                    group.totalCount());
            sections.add(new GroupSection(title, buildOrderedItems(group)));
        }
        groupAdapter.submitList(sections);
        boolean empty = sections.isEmpty();
        getBinding().rvStampGroups.setVisibility(empty ? View.GONE : View.VISIBLE);
        getBinding().tvStampsEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
    }

    @NonNull
    private List<HeritageStampAdapter.StampItem> buildOrderedItems(@NonNull AuthRepository.StampGroup group) {
        List<HeritageStampAdapter.StampItem> collected = new ArrayList<>();
        List<HeritageStampAdapter.StampItem> lockedWithArt = new ArrayList<>();
        List<HeritageStampAdapter.StampItem> lockedWithoutArt = new ArrayList<>();

        if (group.heritageStamp != null) {
            String label = shortHeritageLabel(group.destinationId, group.destinationName);
            String art = StampArtworkResolver.resolve(
                    group.heritageStamp.artworkUrl, group.destinationId, null, group.destinationName);
            HeritageStampAdapter.StampItem item = new HeritageStampAdapter.StampItem(
                    label, art, group.heritageStamp.collected, false);
            categorize(item, collected, lockedWithArt, lockedWithoutArt);
        }

        int fallbackIdx = 1;
        for (AuthRepository.StampEntry entry : group.landmarkStamps) {
            String label = StampArtworkResolver.labelForLandmark(entry.landmarkId);
            if (label == null || label.isEmpty()) {
                label = getString(R.string.stamps_stat_landmarks_label) + " " + fallbackIdx;
            }
            fallbackIdx++;
            String art = StampArtworkResolver.resolve(
                    entry.artworkUrl, group.destinationId, entry.landmarkId, label);
            HeritageStampAdapter.StampItem item = new HeritageStampAdapter.StampItem(
                    label, art, entry.collected, false);
            categorize(item, collected, lockedWithArt, lockedWithoutArt);
        }

        List<HeritageStampAdapter.StampItem> all = new ArrayList<>(group.totalCount());
        all.addAll(collected);
        all.addAll(lockedWithArt);
        all.addAll(lockedWithoutArt);
        return all;
    }

    private static void categorize(
            @NonNull HeritageStampAdapter.StampItem item,
            @NonNull List<HeritageStampAdapter.StampItem> collected,
            @NonNull List<HeritageStampAdapter.StampItem> lockedWithArt,
            @NonNull List<HeritageStampAdapter.StampItem> lockedWithoutArt) {
        if (item.collected) {
            collected.add(item);
        } else if (item.artworkUri != null && !item.artworkUri.isEmpty()) {
            lockedWithArt.add(item);
        } else {
            lockedWithoutArt.add(item);
        }
    }

    @NonNull
    private static String shortHeritageLabel(@Nullable String destinationId, @NonNull String fullName) {
        if ("0193b6a0-0000-7000-8000-000000000001".equalsIgnoreCase(destinationId)) {
            return "Văn Miếu";
        }
        if ("0193b6a0-0000-7000-8000-000000000003".equalsIgnoreCase(destinationId)) {
            return "Hồ Gươm";
        }
        if ("0193b6a0-0000-7000-8000-000000000002".equalsIgnoreCase(destinationId)) {
            return "Hoàng thành";
        }
        return fullName;
    }

    private static final class GroupSection {
        final String heading;
        final List<HeritageStampAdapter.StampItem> items;

        GroupSection(@NonNull String heading, @NonNull List<HeritageStampAdapter.StampItem> items) {
            this.heading = heading;
            this.items = items;
        }
    }

    private static final class GroupAdapter extends RecyclerView.Adapter<GroupAdapter.Holder> {

        private final List<GroupSection> sections = new ArrayList<>();

        void submitList(@NonNull List<GroupSection> next) {
            sections.clear();
            sections.addAll(next);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ItemStampCollectionGroupBinding binding = ItemStampCollectionGroupBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false);
            return new Holder(binding);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            GroupSection section = sections.get(position);
            holder.binding.tvStampGroupTitle.setText(section.heading);
            holder.stampAdapter.submitList(section.items);
        }

        @Override
        public int getItemCount() {
            return sections.size();
        }

        static final class Holder extends RecyclerView.ViewHolder {
            final ItemStampCollectionGroupBinding binding;
            final HeritageStampAdapter stampAdapter;

            Holder(@NonNull ItemStampCollectionGroupBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
                this.stampAdapter = new HeritageStampAdapter(true);
                binding.rvStampGroupGrid.setLayoutManager(new GridLayoutManager(binding.getRoot().getContext(), 3));
                binding.rvStampGroupGrid.setAdapter(stampAdapter);
            }
        }
    }
}
