package vn.edu.usth.hanoilens.ui.journal;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.data.model.JournalPhotoDto;
import vn.edu.usth.hanoilens.databinding.ItemTripPhotoBinding;

/** Thumbnails of a trip. The signed URLs are short-lived and never logged. */
class PhotoAdapter extends RecyclerView.Adapter<PhotoAdapter.Holder> {

    interface OnPhotoClickListener {
        void onPhotoClick(@NonNull JournalPhotoDto photo);
    }

    private final List<JournalPhotoDto> items = new ArrayList<>();
    @Nullable
    private final OnPhotoClickListener onPhotoClick;

    PhotoAdapter() {
        this(null);
    }

    PhotoAdapter(@Nullable OnPhotoClickListener onPhotoClick) {
        this.onPhotoClick = onPhotoClick;
    }

    void submit(List<JournalPhotoDto> photos) {
        items.clear();
        items.addAll(photos);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(ItemTripPhotoBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        JournalPhotoDto photo = items.get(position);
        ImageView image = holder.binding.imgTripPhoto;
        String url = photo.thumbnailUrl();
        if (url == null) {
            Glide.with(image).clear(image);                    // still processing: keep the grey placeholder
        } else {
            Glide.with(image).load(url).centerCrop().into(image);
        }
        holder.itemView.setOnClickListener(onPhotoClick == null ? null : v -> onPhotoClick.onPhotoClick(photo));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final ItemTripPhotoBinding binding;

        Holder(ItemTripPhotoBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
