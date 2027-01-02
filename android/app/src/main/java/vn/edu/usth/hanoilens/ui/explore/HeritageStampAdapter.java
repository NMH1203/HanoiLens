package vn.edu.usth.hanoilens.ui.explore;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.ItemHeritageStampBinding;

/**
 * Stamp tile adapter shared by P10, P15, and P18 (Figma v3 2118:1269 / 2114:814):
 * - Collected: gold dashed frame + full-brightness circular Figma stamp.
 * - Locked with artwork: neutral dashed frame + faded circular stamp (alpha 0.28) + centered padlock.
 * - Locked without artwork: neutral dashed frame + centered padlock.
 */
public class HeritageStampAdapter extends RecyclerView.Adapter<HeritageStampAdapter.Holder> {

    public static final class StampItem {
        public final String label;
        @Nullable public final String artworkUri;
        public final boolean collected;
        public final boolean isNew;

        public StampItem(String label, boolean collected, boolean isNew) {
            this(label, null, collected, isNew);
        }

        public StampItem(String label, @Nullable String artworkUri, boolean collected, boolean isNew) {
            this.label = label;
            this.artworkUri = artworkUri;
            this.collected = collected;
            this.isNew = isNew;
        }
    }

    private final List<StampItem> items = new ArrayList<>();
    private final boolean gridMode;

    public HeritageStampAdapter() {
        this(false);
    }

    public HeritageStampAdapter(boolean gridMode) {
        this.gridMode = gridMode;
    }

    public void submitList(List<StampItem> next) {
        items.clear();
        if (next != null) {
            items.addAll(next);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemHeritageStampBinding binding = ItemHeritageStampBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        if (gridMode) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) binding.getRoot().getLayoutParams();
            if (lp == null) {
                lp = new ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
            } else {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            }
            int bottomMargin = (int) (14 * parent.getResources().getDisplayMetrics().density);
            lp.setMarginEnd(0);
            lp.bottomMargin = bottomMargin;
            binding.getRoot().setLayoutParams(lp);
            binding.tvStampName.setMaxLines(2);
        }
        return new Holder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        StampItem item = items.get(position);
        holder.binding.tvStampName.setText(item.label);
        boolean hasArtwork = item.artworkUri != null && !item.artworkUri.isEmpty();

        if (item.collected) {
            holder.binding.containerStampBox.setBackgroundResource(R.drawable.bg_unlocked_stamp_frame);
            holder.binding.ivStampArtwork.setVisibility(View.VISIBLE);
            holder.binding.ivStampArtwork.setAlpha(1.0f);
            bindArtwork(holder, item.artworkUri);
            holder.binding.ivStampLock.setVisibility(View.GONE);
            holder.binding.tvStampNewBadge.setVisibility(item.isNew ? View.VISIBLE : View.GONE);
        } else if (hasArtwork) {
            // Figma v3 locked state (P15 2118:1269 & P10 2114:814): faded circular stamp behind centered padlock.
            holder.binding.containerStampBox.setBackgroundResource(R.drawable.bg_stamp_slot_dashed);
            holder.binding.ivStampArtwork.setVisibility(View.VISIBLE);
            holder.binding.ivStampArtwork.setAlpha(0.28f);
            bindArtwork(holder, item.artworkUri);
            holder.binding.ivStampLock.setVisibility(View.VISIBLE);
            holder.binding.tvStampNewBadge.setVisibility(View.GONE);
        } else {
            holder.binding.containerStampBox.setBackgroundResource(R.drawable.bg_stamp_slot_dashed);
            holder.binding.ivStampArtwork.setVisibility(View.GONE);
            holder.binding.ivStampArtwork.setAlpha(1.0f);
            holder.binding.ivStampLock.setVisibility(View.VISIBLE);
            holder.binding.tvStampNewBadge.setVisibility(View.GONE);
        }
    }

    private static void bindArtwork(@NonNull Holder holder, @Nullable String artworkUri) {
        if (artworkUri != null && !artworkUri.isEmpty()) {
            // Bundled APK assets are already local files; bypass Glide disk cache so updated assets appear immediately.
            DiskCacheStrategy cacheStrategy = artworkUri.startsWith("file:///android_asset/")
                    ? DiskCacheStrategy.NONE
                    : DiskCacheStrategy.AUTOMATIC;
            Glide.with(holder.binding.ivStampArtwork)
                    .load(artworkUri)
                    .diskCacheStrategy(cacheStrategy)
                    .placeholder(R.drawable.illus_stamp_long_bien_small)
                    .error(R.drawable.illus_stamp_long_bien_small)
                    .fitCenter()
                    .into(holder.binding.ivStampArtwork);
        } else {
            Glide.with(holder.binding.ivStampArtwork).clear(holder.binding.ivStampArtwork);
            holder.binding.ivStampArtwork.setImageResource(R.drawable.illus_stamp_long_bien_small);
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ItemHeritageStampBinding binding;

        Holder(ItemHeritageStampBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
