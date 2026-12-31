package vn.edu.usth.hanoilens.ui.journal;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.CollectedStampDto;
import vn.edu.usth.hanoilens.data.model.DestinationStampsDto;
import vn.edu.usth.hanoilens.databinding.ItemStampCellBinding;
import vn.edu.usth.hanoilens.databinding.ItemStampHeaderBinding;

/**
 * The stamp collection (P15/P28) as one grid: a full-width header per heritage, then its heritage stamp and landmark
 * stamps. A collected stamp is filled, a missing one is dashed. The stamp payload has no names, so landmark labels come
 * from the landmark lists, and fall back to "Công trình n" until those arrive.
 */
class StampAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    static final int SPAN_COUNT = 3;
    private static final int TYPE_HEADER = 0;
    private static final int TYPE_CELL = 1;

    interface OnStampClick {
        void onClick(Row row);
    }

    /** One grid row: a heritage header, or one stamp cell. */
    static class Row {
        final int type;
        final String destinationName;
        final String progress;
        final CollectedStampDto stamp;
        final boolean heritage;
        final String label;

        Row(int type, String destinationName, String progress, CollectedStampDto stamp, boolean heritage, String label) {
            this.type = type;
            this.destinationName = destinationName;
            this.progress = progress;
            this.stamp = stamp;
            this.heritage = heritage;
            this.label = label;
        }
    }

    private final OnStampClick listener;
    private final List<Row> rows = new ArrayList<>();

    StampAdapter(OnStampClick listener) {
        this.listener = listener;
    }

    void submit(Context context, List<DestinationStampsDto> groups, Map<String, String> landmarkNames) {
        rows.clear();
        for (DestinationStampsDto group : groups) {
            String name = group.getDestination() == null || group.getDestination().getName() == null
                    ? context.getString(R.string.jr_unknown_heritage) : group.getDestination().getName();
            rows.add(new Row(TYPE_HEADER, name, context.getString(R.string.jr_stamp_group_progress,
                    group.collected(), group.total()), null, false, null));
            if (group.getHeritageStamp() != null) {
                rows.add(new Row(TYPE_CELL, name, null, group.getHeritageStamp(), true,
                        context.getString(R.string.jr_stamp_heritage_label)));
            }
            int n = 0;
            for (CollectedStampDto stamp : group.getLandmarkStamps()) {
                n++;
                String landmarkName = landmarkNames == null ? null : landmarkNames.get(stamp.getLandmarkId());
                rows.add(new Row(TYPE_CELL, name, null, stamp, false, landmarkName != null ? landmarkName
                        : context.getString(R.string.jr_stamp_landmark_n, n)));
            }
        }
        notifyDataSetChanged();
    }

    boolean isHeader(int position) {
        return rows.get(position).type == TYPE_HEADER;
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).type;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_HEADER) {
            return new HeaderHolder(ItemStampHeaderBinding.inflate(inflater, parent, false));
        }
        return new CellHolder(ItemStampCellBinding.inflate(inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Row row = rows.get(position);
        if (holder instanceof HeaderHolder) {
            HeaderHolder h = (HeaderHolder) holder;
            h.binding.tvStampGroupName.setText(row.destinationName);
            h.binding.tvStampGroupProgress.setText(row.progress);
            return;
        }
        ItemStampCellBinding b = ((CellHolder) holder).binding;
        boolean collected = row.stamp.isCollected();
        b.frameStamp.setBackgroundResource(collected ? R.drawable.bg_stamp_collected : R.drawable.bg_stamp_locked);
        b.tvStampLabel.setText(row.label);
        String art = row.stamp.getArtworkUrl();
        if (collected && art != null && !art.isEmpty()) {
            b.imgStampArt.setVisibility(View.VISIBLE);
            b.tvStampSymbol.setVisibility(View.GONE);
            Glide.with(b.imgStampArt).load(art).circleCrop().into(b.imgStampArt);
        } else {
            b.imgStampArt.setVisibility(View.GONE);
            b.tvStampSymbol.setVisibility(View.VISIBLE);
            b.tvStampSymbol.setText(collected ? "✓" : "?");
        }
        b.layoutStampCell.setAlpha(collected ? 1f : 0.7f);
        b.layoutStampCell.setOnClickListener(v -> listener.onClick(row));
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    static class HeaderHolder extends RecyclerView.ViewHolder {
        final ItemStampHeaderBinding binding;

        HeaderHolder(ItemStampHeaderBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    static class CellHolder extends RecyclerView.ViewHolder {
        final ItemStampCellBinding binding;

        CellHolder(ItemStampCellBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
