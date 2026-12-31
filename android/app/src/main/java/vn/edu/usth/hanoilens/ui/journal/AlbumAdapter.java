package vn.edu.usth.hanoilens.ui.journal;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.JournalAlbumDto;
import vn.edu.usth.hanoilens.databinding.ItemJournalAlbumBinding;

/** Compact album cards (P32 "Album" block). Opening an album (P37) arrives with the album backend and screens. */
class AlbumAdapter extends RecyclerView.Adapter<AlbumAdapter.Holder> {

    private final List<JournalAlbumDto> items = new ArrayList<>();

    void submit(List<JournalAlbumDto> albums) {
        items.clear();
        items.addAll(albums);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(ItemJournalAlbumBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        JournalAlbumDto album = items.get(position);
        String title = album.getTitle();
        holder.binding.tvAlbumTitle.setText(title == null || title.isEmpty()
                ? holder.binding.getRoot().getContext().getString(R.string.jr_albums_title) : title);
        holder.binding.tvAlbumState.setText(stateLabel(album));
    }

    /** Processing and failed states win over the kind: the user should see that an album is not ready. */
    static int stateLabel(JournalAlbumDto album) {
        if ("FAILED".equals(album.getStatus())) {
            return R.string.jr_album_failed;
        }
        if ("PENDING".equals(album.getStatus()) || "PROCESSING".equals(album.getStatus())) {
            return R.string.jr_album_processing;
        }
        return album.isAutomatic() ? R.string.jr_album_auto : R.string.jr_album_mine;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final ItemJournalAlbumBinding binding;

        Holder(ItemJournalAlbumBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
