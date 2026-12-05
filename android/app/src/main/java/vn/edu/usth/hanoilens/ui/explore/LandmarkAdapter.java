package vn.edu.usth.hanoilens.ui.explore;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.databinding.ItemLandmarkBinding;

/** Read-only landmark rows on the heritage preview. No locked/unlocked state before arrival. */
public class LandmarkAdapter extends ListAdapter<LandmarkDto, LandmarkAdapter.ViewHolder> {

    private static final DiffUtil.ItemCallback<LandmarkDto> DIFF = new DiffUtil.ItemCallback<LandmarkDto>() {
        @Override
        public boolean areItemsTheSame(@NonNull LandmarkDto oldItem, @NonNull LandmarkDto newItem) {
            return oldItem.getId().equals(newItem.getId());
        }

        @Override
        public boolean areContentsTheSame(@NonNull LandmarkDto oldItem, @NonNull LandmarkDto newItem) {
            return oldItem.getName().equals(newItem.getName());
        }
    };

    public LandmarkAdapter() {
        super(DIFF);
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemLandmarkBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        holder.bind(getItem(position));
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        private final ItemLandmarkBinding binding;

        ViewHolder(@NonNull ItemLandmarkBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull LandmarkDto landmark) {
            binding.tvLandmarkName.setText(landmark.getName());
            String description = landmark.getDescription();
            boolean hasDescription = description != null && !description.trim().isEmpty();
            binding.tvLandmarkDescription.setText(description);
            binding.tvLandmarkDescription.setVisibility(hasDescription ? View.VISIBLE : View.GONE);
        }
    }
}
