package vn.edu.usth.hanoilens.ui.events;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import java.util.Locale;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.EventDto;
import vn.edu.usth.hanoilens.data.model.GeoPointDto;
import vn.edu.usth.hanoilens.databinding.FragmentEventDetailBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.EventsViewModel;

/**
 * P13 / P13b Chi tiết sự kiện: time, venue, description, source and when it was verified. With a heritage site the
 * page offers "Xem di sản" (P10, when that screen exists); without one it offers "Tạo kỷ niệm sự kiện" (P14), which is
 * not available once the event has ended (F8). "Chỉ đường" opens an installed maps app at the venue's public point.
 */
public class EventDetailFragment extends BaseFragment<FragmentEventDetailBinding> {

    public static final String ARG_EVENT_ID = "eventId";

    private EventsViewModel viewModel;

    @Override
    protected FragmentEventDetailBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentEventDetailBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(EventsViewModel.class);
        String eventId = getArguments() == null ? null : getArguments().getString(ARG_EVENT_ID);
        if (eventId == null) {
            NavHostFragment.findNavController(this).popBackStack();
            return;
        }

        getBinding().btnEventsBack.setOnClickListener(v -> NavHostFragment.findNavController(this).popBackStack());
        getBinding().btnEventRetry.setOnClickListener(v -> viewModel.loadEvent(eventId));
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading ->
                getBinding().progressEventDetail.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE));
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
            boolean has = error != null && !error.isEmpty();
            getBinding().tvEventDetailError.setText(error);
            getBinding().groupEventDetailError.setVisibility(has ? View.VISIBLE : View.GONE);
            if (has) {
                getBinding().scrollEventDetail.setVisibility(View.GONE);
            }
        });
        viewModel.getEvent().observe(getViewLifecycleOwner(), this::show);
        if (viewModel.getEvent().getValue() == null) {
            viewModel.loadEvent(eventId);
        }
    }

    private void show(@Nullable EventDto event) {
        if (event == null) {
            return;
        }
        getBinding().scrollEventDetail.setVisibility(View.VISIBLE);
        getBinding().tvEventDetailTitle.setText(event.getTitle());
        getBinding().tvEventDetailPhase.setText(EventFormat.phaseLabel(event.getStatus()));
        getBinding().tvEventDetailPhase.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(), EventFormat.phaseColor(event.getStatus()))));
        getBinding().tvEventDetailWhen.setText(EventFormat.when(event));
        getBinding().tvEventDetailVenue.setText(EventFormat.venueLine(requireContext(), event));
        String summary = event.getSummary();
        getBinding().tvEventDetailSummary.setText(summary == null || summary.isEmpty()
                ? getString(R.string.evt_no_description) : summary);

        // Source and verification: the data comes from an official page and was checked on a date.
        String host = host(event.getSourceUrl());
        getBinding().tvEventDetailSource.setText(host == null ? getString(R.string.evt_source_unknown)
                : getString(R.string.evt_source_line, host, EventFormat.date(event.lastVerified())));
        boolean canOpenSource = host != null;
        getBinding().btnEventOpenSource.setVisibility(canOpenSource ? View.VISIBLE : View.GONE);
        getBinding().btnEventOpenSource.setOnClickListener(v -> open(Uri.parse(event.getSourceUrl())));

        // Directions: public venue point only, never the user's position.
        GeoPointDto point = event.getVenue() == null ? null : event.getVenue().getPosition();
        getBinding().btnEventDirections.setVisibility(point == null ? View.GONE : View.VISIBLE);
        if (point != null) {
            getBinding().btnEventDirections.setOnClickListener(v -> openDirections(event, point));
        }

        showPrimaryAction(event);
    }

    private void showPrimaryAction(EventDto event) {
        NavController nav = NavHostFragment.findNavController(this);
        boolean linked = event.getDestinationId() != null;
        int heritageId = getResources().getIdentifier("nav_heritage_preview", "id", requireContext().getPackageName());
        boolean heritageAvailable = linked && heritageId != 0 && nav.getGraph().findNode(heritageId) != null;

        getBinding().btnEventHeritage.setVisibility(heritageAvailable ? View.VISIBLE : View.GONE);
        if (heritageAvailable) {
            getBinding().btnEventHeritage.setOnClickListener(v -> {
                Bundle args = new Bundle();
                args.putString("destinationId", event.getDestinationId());      // P10 reads this argument (T17)
                nav.navigate(heritageId, args);
            });
        }

        boolean memory = !linked && !event.isEnded();
        getBinding().btnEventMemory.setVisibility(memory ? View.VISIBLE : View.GONE);
        getBinding().btnEventMemory.setOnClickListener(v -> {
            Bundle args = new Bundle();
            args.putString(ARG_EVENT_ID, event.getId());
            nav.navigate(R.id.nav_event_memory, args);
        });
        getBinding().tvEventEndedNote.setVisibility(!linked && event.isEnded() ? View.VISIBLE : View.GONE);
    }

    private void openDirections(EventDto event, GeoPointDto point) {
        String label = Uri.encode(event.getTitle());
        Uri geo = Uri.parse(String.format(Locale.US, "geo:%f,%f?q=%f,%f(%s)",
                point.getLatitude(), point.getLongitude(), point.getLatitude(), point.getLongitude(), label));
        Uri web = Uri.parse(String.format(Locale.US, "https://www.google.com/maps/search/?api=1&query=%f,%f",
                point.getLatitude(), point.getLongitude()));
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, geo));
        } catch (ActivityNotFoundException noMapsApp) {
            open(web);                                                // no maps app installed: open the web map
        }
    }

    /** Only https links are opened (the API already guarantees it; the client does not rely on that). */
    private void open(Uri uri) {
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException ex) {
            Toast.makeText(requireContext(), R.string.evt_no_browser, Toast.LENGTH_SHORT).show();
        }
    }

    @Nullable
    private static String host(@Nullable String url) {
        if (url == null) {
            return null;
        }
        Uri uri = Uri.parse(url);
        return "https".equalsIgnoreCase(uri.getScheme()) ? uri.getHost() : null;
    }
}
