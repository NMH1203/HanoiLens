package vn.edu.usth.hanoilens.ui.journal;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.databinding.ItemJournalTripBinding;

/** Journey cards of the Journal (UI_DESIGN "Journey card"): status, heritage, dates and progress. */
class TripAdapter extends RecyclerView.Adapter<TripAdapter.Holder> {

    interface OnTripClick {
        void onClick(VisitDto visit);
    }

    private final OnTripClick listener;
    private final List<VisitDto> items = new ArrayList<>();

    TripAdapter(OnTripClick listener) {
        this.listener = listener;
    }

    void submit(List<VisitDto> trips) {
        items.clear();
        items.addAll(trips);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(ItemJournalTripBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        VisitDto visit = items.get(position);
        Context context = holder.binding.getRoot().getContext();
        ItemJournalTripBinding b = holder.binding;
        b.tvTripDestination.setText(JournalFormat.heritageName(context, visit));
        b.tvTripWhen.setText(JournalFormat.when(context, visit));
        b.tvTripProgress.setText(JournalFormat.progress(context, visit));
        b.tvTripStatus.setText(JournalFormat.statusLabel(visit.getStatus()));
        b.tvTripStatus.setBackgroundTintList(ColorStateList.valueOf(
                ContextCompat.getColor(context, JournalFormat.statusColor(visit.getStatus()))));
        b.getRoot().setOnClickListener(v -> listener.onClick(visit));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final ItemJournalTripBinding binding;

        Holder(ItemJournalTripBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
