package vn.edu.usth.hanoilens.ui.journal;

import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.data.model.PhotoDto;
import vn.edu.usth.hanoilens.databinding.ItemPhotoViewerPageBinding;

/**
 * {@code ViewPager2} adapter for P34 full-screen photo viewing. Triggers a single silent signed-URL
 * refresh callback when Glide fails to load an expired presigned URL.
 */
public class PhotoViewerPagerAdapter extends RecyclerView.Adapter<PhotoViewerPagerAdapter.PageHolder> {

    public interface OnUrlExpiredListener {
        void onUrlExpired(@NonNull String photoId);
    }

    private final List<PhotoDto> items = new ArrayList<>();
    private final OnUrlExpiredListener expiredListener;

    public PhotoViewerPagerAdapter(@NonNull OnUrlExpiredListener expiredListener) {
        this.expiredListener = expiredListener;
    }

    public void submitList(@NonNull List<PhotoDto> newItems) {
        items.clear();
        items.addAll(newItems);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public PageHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemPhotoViewerPageBinding binding = ItemPhotoViewerPageBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new PageHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull PageHolder holder, int position) {
        holder.bind(items.get(position), expiredListener);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class PageHolder extends RecyclerView.ViewHolder {
        private final ItemPhotoViewerPageBinding binding;

        PageHolder(@NonNull ItemPhotoViewerPageBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull PhotoDto photo, @NonNull OnUrlExpiredListener expiredListener) {
            String displayUrl = photo.resolveDisplayUrl();
            if (displayUrl == null) {
                binding.progressViewerItem.setVisibility(View.VISIBLE);
                Glide.with(binding.ivViewerPhoto).clear(binding.ivViewerPhoto);
                return;
            }
            binding.progressViewerItem.setVisibility(View.VISIBLE);
            Glide.with(binding.ivViewerPhoto)
                    .load(displayUrl)
                    .listener(new RequestListener<Drawable>() {
                        @Override
                        public boolean onLoadFailed(
                                @Nullable GlideException e,
                                @Nullable Object model,
                                @NonNull Target<Drawable> target,
                                boolean isFirstResource) {
                            binding.progressViewerItem.setVisibility(View.GONE);
                            if (photo.getId() != null) {
                                expiredListener.onUrlExpired(photo.getId());
                            }
                            return false;
                        }

                        @Override
                        public boolean onResourceReady(
                                @NonNull Drawable resource,
                                @NonNull Object model,
                                Target<Drawable> target,
                                @NonNull DataSource dataSource,
                                boolean isFirstResource) {
                            binding.progressViewerItem.setVisibility(View.GONE);
                            return false;
                        }
                    })
                    .into(binding.ivViewerPhoto);
        }
    }
}
