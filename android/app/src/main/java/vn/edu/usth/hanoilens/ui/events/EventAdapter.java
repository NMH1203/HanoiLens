package vn.edu.usth.hanoilens.ui.events;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.EventDto;
import vn.edu.usth.hanoilens.databinding.ItemEventCardBinding;

/** Event cards (Figma v3 2111:115): date block, phase pill, title, venue and time. */
public class EventAdapter extends RecyclerView.Adapter<EventAdapter.Holder> {

    public interface OnEventClick {
        void onClick(EventDto event);
    }

    private final OnEventClick listener;
    private final int fixedWidthPx;            // > 0: fixed-width card; 0: full width
    private final List<EventDto> items = new ArrayList<>();

    public EventAdapter(OnEventClick listener, int fixedWidthPx) {
        this.listener = listener;
        this.fixedWidthPx = fixedWidthPx;
    }

    public void submit(List<EventDto> events) {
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
        Context ctx = b.getRoot().getContext();

        String day = EventFormat.dayOfMonth(event);
        String month = EventFormat.shortMonth(ctx, event);
        if (!day.isEmpty() && !month.isEmpty()) {
            b.tvEventDay.setText(day);
            b.tvEventMonth.setText(month);
            b.layoutEventDate.setVisibility(View.VISIBLE);
        } else {
            b.layoutEventDate.setVisibility(View.GONE);
        }

        b.tvEventTitle.setText(event.getTitle());
        b.tvEventVenue.setText(EventFormat.venueAndTimeLine(ctx, event));
        b.tvEventPhase.setText(EventFormat.phaseLabel(event.getStatus()));
        b.tvEventPhase.setBackgroundTintList(ColorStateList.valueOf(
                ContextCompat.getColor(ctx, EventFormat.phaseColor(event.getStatus()))));
        b.tvEventPhase.setTextColor(ContextCompat.getColor(ctx, EventFormat.phaseTextColor(event.getStatus())));

        String startDate = EventFormat.date(event.start());
        boolean showUpcomingDate = EventDto.SCHEDULED.equals(event.getStatus()) && !startDate.isEmpty();
        b.tvEventStartDate.setVisibility(showUpcomingDate ? View.VISIBLE : View.GONE);
        if (showUpcomingDate) {
            b.tvEventStartDate.setText(ctx.getString(R.string.evt_scheduled_date_short, startDate));
        }

        b.getRoot().setAlpha(event.isEnded() ? 0.6f : 1.0f);
        b.getRoot().setOnClickListener(v -> listener.onClick(event));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    public static class Holder extends RecyclerView.ViewHolder {
        final ItemEventCardBinding binding;

        Holder(ItemEventCardBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
