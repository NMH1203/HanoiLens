package vn.edu.usth.hanoilens.ui.explore;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.databinding.ItemDestinationCardBinding;
import vn.edu.usth.hanoilens.util.HeritageLabels;

/** Heritage card list shared by Explore home, Search and the heritage list. */
public class DestinationAdapter extends ListAdapter<DestinationEntity, DestinationAdapter.ViewHolder> {

    public interface OnDestinationClickListener {
        void onDestinationClick(@NonNull DestinationEntity destination);
    }

    private static final DiffUtil.ItemCallback<DestinationEntity> DIFF = new DiffUtil.ItemCallback<DestinationEntity>() {
        @Override
        public boolean areItemsTheSame(@NonNull DestinationEntity oldItem, @NonNull DestinationEntity newItem) {
            return oldItem.getId().equals(newItem.getId());
        }

        @Override
        public boolean areContentsTheSame(@NonNull DestinationEntity oldItem, @NonNull DestinationEntity newItem) {
            return safeEquals(oldItem.getName(), newItem.getName())
                    && safeEquals(oldItem.getSummary(), newItem.getSummary())
                    && safeEquals(oldItem.getDistrict(), newItem.getDistrict())
                    && safeEquals(oldItem.getArea(), newItem.getArea())
                    && safeEquals(oldItem.getCoverImageUrl(), newItem.getCoverImageUrl())
                    && oldItem.getLandmarkCount() == newItem.getLandmarkCount();
        }

        private boolean safeEquals(String a, String b) {
            return a == null ? b == null : a.equals(b);
        }
    };

    private final OnDestinationClickListener listener;

    public DestinationAdapter(@NonNull OnDestinationClickListener listener) {
        super(DIFF);
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemDestinationCardBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        holder.bind(getItem(position), listener);
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        super.onViewRecycled(holder);
        Glide.with(holder.binding.ivDestinationCover).clear(holder.binding.ivDestinationCover);
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        private final ItemDestinationCardBinding binding;

        ViewHolder(@NonNull ItemDestinationCardBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull DestinationEntity destination, @NonNull OnDestinationClickListener listener) {
            Context context = binding.getRoot().getContext();
            binding.tvDestinationName.setText(destination.getName());
            binding.tvDestinationMeta.setText(HeritageLabels.districtAndArea(
                    context, destination.getDistrict(), destination.getArea()));
            binding.tvDestinationSummary.setText(destination.getSummary());

            int landmarks = destination.getLandmarkCount();
            if (landmarks > 0) {
                binding.tvDestinationLandmarks.setText(context.getString(R.string.heritage_landmarks_count, landmarks));
                binding.tvDestinationLandmarks.setVisibility(View.VISIBLE);
            } else {
                binding.tvDestinationLandmarks.setVisibility(View.GONE);
            }

            // One drawable for loading, failed and no cover yet so a card never shows a bare grey box.
            Glide.with(binding.ivDestinationCover)
                    .load(destination.getCoverImageUrl())
                    .placeholder(R.drawable.bg_cover_placeholder)
                    .error(R.drawable.bg_cover_placeholder)
                    .fallback(R.drawable.bg_cover_placeholder)
                    .centerCrop()
                    .into(binding.ivDestinationCover);
            binding.cardDestination.setOnClickListener(v -> listener.onDestinationClick(destination));
        }
    }
}
