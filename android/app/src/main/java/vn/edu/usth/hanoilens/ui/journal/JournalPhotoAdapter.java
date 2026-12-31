package vn.edu.usth.hanoilens.ui.journal;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.ItemJournalPhotoBinding;
import vn.edu.usth.hanoilens.databinding.ItemUploadPhotoTileBinding;

/**
 * Reusable 3-column photo grid adapter for P32, P33, P36 (with optional device-upload tile and
 * numbered selection badges), and P37.
 */
public class JournalPhotoAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int TYPE_UPLOAD_TILE = 0;
    private static final int TYPE_PHOTO_TILE = 1;

    public static final class PhotoTile {
        public final String id;
        @Nullable public final String visitId;
        @Nullable public final String imageUrl;
        public final boolean fromDevice;

        public PhotoTile(String id, @Nullable String visitId, @Nullable String imageUrl) {
            this(id, visitId, imageUrl, false);
        }

        public PhotoTile(String id, @Nullable String visitId, @Nullable String imageUrl, boolean fromDevice) {
            this.id = id;
            this.visitId = visitId;
            this.imageUrl = imageUrl;
            this.fromDevice = fromDevice;
        }
    }

    public interface OnTileClick {
        void onClick(PhotoTile tile);
    }

    private final List<PhotoTile> items = new ArrayList<>();
    private final List<String> orderedSelectedIds = new ArrayList<>();
    private final boolean selectable;
    @Nullable private final OnTileClick clickListener;
    @Nullable private Runnable uploadTileClickListener;

    public JournalPhotoAdapter(boolean selectable, @Nullable OnTileClick clickListener) {
        this.selectable = selectable;
        this.clickListener = clickListener;
    }

    public void setUploadTileClickListener(@Nullable Runnable listener) {
        this.uploadTileClickListener = listener;
        notifyDataSetChanged();
    }

    public void submitList(List<PhotoTile> next) {
        items.clear();
        if (next != null) {
            items.addAll(next);
        }
        notifyDataSetChanged();
    }

    public void setSelectedIds(Set<String> ids) {
        orderedSelectedIds.clear();
        if (ids != null) {
            orderedSelectedIds.addAll(new LinkedHashSet<>(ids));
        }
        notifyDataSetChanged();
    }

    private boolean hasUploadTile() {
        return uploadTileClickListener != null;
    }

    @Override
    public int getItemViewType(int position) {
        if (hasUploadTile() && position == 0) {
            return TYPE_UPLOAD_TILE;
        }
        return TYPE_PHOTO_TILE;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_UPLOAD_TILE) {
            return new UploadHolder(ItemUploadPhotoTileBinding.inflate(inflater, parent, false));
        }
        return new PhotoHolder(ItemJournalPhotoBinding.inflate(inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (holder instanceof UploadHolder) {
            ((UploadHolder) holder).binding.cardUploadTile.setOnClickListener(v -> {
                if (uploadTileClickListener != null) {
                    uploadTileClickListener.run();
                }
            });
            return;
        }

        int photoIdx = hasUploadTile() ? position - 1 : position;
        PhotoTile tile = items.get(photoIdx);
        PhotoHolder ph = (PhotoHolder) holder;
        if (tile.imageUrl != null && !tile.imageUrl.isEmpty()) {
            Glide.with(ph.binding.ivPhotoTile)
                    .load(tile.imageUrl)
                    .placeholder(R.drawable.bg_cover_placeholder)
                    .centerCrop()
                    .into(ph.binding.ivPhotoTile);
        } else {
            ph.binding.ivPhotoTile.setImageResource(R.drawable.bg_cover_placeholder);
        }

        int orderIndex = selectable ? orderedSelectedIds.indexOf(tile.id) : -1;
        boolean selected = orderIndex >= 0;
        ph.binding.badgePhotoSelected.setVisibility(selected ? View.VISIBLE : View.GONE);
        ph.binding.badgePhotoUnselected.setVisibility(selectable && !selected ? View.VISIBLE : View.GONE);
        if (selected) {
            ph.binding.tvPhotoSelectedOrder.setText(String.valueOf(orderIndex + 1));
        }
        ph.binding.tvPhotoSourceBadge.setVisibility(tile.fromDevice ? View.VISIBLE : View.GONE);

        int strokePx = selected
                ? Math.round(2.5f * ph.binding.getRoot().getResources().getDisplayMetrics().density)
                : 0;
        ph.binding.cardPhotoTile.setStrokeWidth(strokePx);
        ph.binding.cardPhotoTile.setOnClickListener(v -> {
            if (clickListener != null) {
                clickListener.onClick(tile);
            }
        });
    }

    @Override
    public int getItemCount() {
        return items.size() + (hasUploadTile() ? 1 : 0);
    }

    static final class PhotoHolder extends RecyclerView.ViewHolder {
        final ItemJournalPhotoBinding binding;

        PhotoHolder(ItemJournalPhotoBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    static final class UploadHolder extends RecyclerView.ViewHolder {
        final ItemUploadPhotoTileBinding binding;

        UploadHolder(ItemUploadPhotoTileBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
