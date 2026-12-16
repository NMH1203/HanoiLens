package vn.edu.usth.hanoilens.ui.events;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.data.model.EventDto;
import vn.edu.usth.hanoilens.databinding.ItemEventCardBinding;

/** Event cards (UI_DESIGN "Event card"): title, time, venue and a phase label. */
class EventAdapter extends RecyclerView.Adapter<EventAdapter.Holder> {

    interface OnEventClick {
        void onClick(EventDto event);
    }

    private final OnEventClick listener;
    private final int fixedWidthPx;            // > 0: a card of this width (horizontal strip); 0: full width
    private final List<EventDto> items = new ArrayList<>();

    EventAdapter(OnEventClick listener, int fixedWidthPx) {
        this.listener = listener;
        this.fixedWidthPx = fixedWidthPx;
    }

    void submit(List<EventDto> events) {
        items.clear();
        items.addAll(events);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemEventCardBinding binding = ItemEventCardBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        if (fixedWidthPx > 0) {
            ViewGroup.LayoutParams params = binding.getRoot().getLayoutParams();
            params.width = fixedWidthPx;
            binding.getRoot().setLayoutParams(params);
        }
        return new Holder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        EventDto event = items.get(position);
        ItemEventCardBinding b = holder.binding;
        b.tvEventTitle.setText(event.getTitle());
        b.tvEventWhen.setText(EventFormat.when(event));
        b.tvEventVenue.setText(EventFormat.venueLine(b.getRoot().getContext(), event));
        b.tvEventPhase.setText(EventFormat.phaseLabel(event.getStatus()));
        b.tvEventPhase.setBackgroundTintList(ColorStateList.valueOf(
                ContextCompat.getColor(b.getRoot().getContext(), EventFormat.phaseColor(event.getStatus()))));
        b.getRoot().setOnClickListener(v -> listener.onClick(event));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final ItemEventCardBinding binding;

        Holder(ItemEventCardBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
