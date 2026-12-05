package vn.edu.usth.hanoilens.ui.explore;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import vn.edu.usth.hanoilens.databinding.ItemListEndBinding;

/** Footer row "Bạn đã xem hết" (UI_DESIGN L6), shown once the last page has been loaded. */
public class ListEndAdapter extends RecyclerView.Adapter<ListEndAdapter.ViewHolder> {

    private boolean visible = false;

    public void setVisible(boolean newVisible) {
        if (newVisible == visible) return;
        visible = newVisible;
        if (visible) {
            notifyItemInserted(0);
        } else {
            notifyItemRemoved(0);
        }
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemListEndBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        // Static text.
    }

    @Override
    public int getItemCount() {
        return visible ? 1 : 0;
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        ViewHolder(@NonNull ItemListEndBinding binding) {
            super(binding.getRoot());
        }
    }
}
