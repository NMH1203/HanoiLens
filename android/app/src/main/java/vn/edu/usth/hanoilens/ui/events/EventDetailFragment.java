package vn.edu.usth.hanoilens.ui.events;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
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
 * P13 / P13b Chi tiết sự kiện (Figma v3 2118:1185 / 2128:1623): unified back bar, hero banner,
 * structured metadata rows, linked-heritage card or standalone note, and fixed bottom action bar.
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

        getBinding().includeEventDetailTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());
        getBinding().btnEventRetry.setOnClickListener(v -> viewModel.loadEvent(eventId));
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading ->
                getBinding().progressEventDetail.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE));
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
            boolean has = error != null && !error.isEmpty();
            getBinding().tvEventDetailError.setText(error);
            getBinding().groupEventDetailError.setVisibility(has ? View.VISIBLE : View.GONE);
            if (has) {
                getBinding().scrollEventDetail.setVisibility(View.GONE);
                getBinding().barEventActions.setVisibility(View.GONE);
                getBinding().dividerEventActions.setVisibility(View.GONE);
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
        getBinding().includeEventDetailTopBar.getRoot().setTitle(event.getTitle());
        getBinding().tvEventDetailTitle.setText(event.getTitle());

        getBinding().tvEventDetailPhase.setText(EventFormat.phaseLabel(event.getStatus()));
        getBinding().tvEventDetailPhase.setBackgroundTintList(ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(), EventFormat.phaseColor(event.getStatus()))));
        getBinding().tvEventDetailPhase.setTextColor(
                ContextCompat.getColor(requireContext(), EventFormat.phaseTextColor(event.getStatus())));

        String whenText = EventFormat.when(event);
        if (EventDto.SCHEDULED.equals(event.getStatus()) && !whenText.isEmpty()) {
            whenText = getString(R.string.evt_scheduled_when_detail, whenText);
        }
        getBinding().tvEventDetailWhen.setText(whenText);
        getBinding().tvEventDetailVenue.setText(EventFormat.venueLine(requireContext(), event));
        String summary = event.getSummary();
        getBinding().tvEventDetailSummary.setText(summary == null || summary.isEmpty()
                ? getString(R.string.evt_no_description) : summary);

        String host = host(event.getSourceUrl());
        getBinding().tvEventDetailSource.setText(host == null ? getString(R.string.evt_source_unknown)
                : getString(R.string.evt_source_line, host, EventFormat.date(event.lastVerified())));
        boolean canOpenSource = host != null;
        getBinding().ivEventSourceExternal.setVisibility(canOpenSource ? View.VISIBLE : View.GONE);
        getBinding().rowEventSource.setClickable(canOpenSource);
        getBinding().rowEventSource.setOnClickListener(canOpenSource
                ? v -> open(Uri.parse(event.getSourceUrl())) : null);

        GeoPointDto point = event.getVenue() == null ? null : event.getVenue().getPosition();
        boolean hasDirections = point != null;
        getBinding().btnEventDirections.setVisibility(hasDirections ? View.VISIBLE : View.GONE);
        if (hasDirections) {
            getBinding().btnEventDirections.setOnClickListener(v -> openDirections(event, point));
        }

        showPrimaryAction(event, hasDirections);
    }

    private void showPrimaryAction(EventDto event, boolean hasDirections) {
        NavController nav = NavHostFragment.findNavController(this);
        boolean linked = event.getDestinationId() != null;
        int heritageId = getResources().getIdentifier("nav_heritage_preview", "id", requireContext().getPackageName());
        boolean heritageAvailable = linked && heritageId != 0 && nav.getGraph().findNode(heritageId) != null;

        View.OnClickListener openHeritage = v -> {
            Bundle args = new Bundle();
            args.putString("destinationId", event.getDestinationId());
            nav.navigate(heritageId, args);
        };

        getBinding().cardEventLinkedHeritage.setVisibility(heritageAvailable ? View.VISIBLE : View.GONE);
        if (heritageAvailable) {
            String venueName = event.getVenue() != null && event.getVenue().getName() != null
                    ? event.getVenue().getName() : getString(R.string.evt_linked_heritage_action);
            getBinding().tvEventLinkedHeritageName.setText(venueName);
            getBinding().cardEventLinkedHeritage.setOnClickListener(openHeritage);
        }

        getBinding().btnEventHeritage.setVisibility(heritageAvailable ? View.VISIBLE : View.GONE);
        if (heritageAvailable) {
            getBinding().btnEventHeritage.setOnClickListener(openHeritage);
        }

        boolean memory = !linked && !event.isEnded();
        getBinding().btnEventMemory.setVisibility(memory ? View.VISIBLE : View.GONE);
        getBinding().btnEventMemory.setOnClickListener(v -> {
            Bundle args = new Bundle();
            args.putString(ARG_EVENT_ID, event.getId());
            nav.navigate(R.id.nav_event_memory, args);
        });
        getBinding().tvEventEndedNote.setVisibility(!linked && event.isEnded() ? View.VISIBLE : View.GONE);

        boolean anyAction = hasDirections || heritageAvailable || memory;
        getBinding().barEventActions.setVisibility(anyAction ? View.VISIBLE : View.GONE);
        getBinding().dividerEventActions.setVisibility(anyAction ? View.VISIBLE : View.GONE);

        // Remove start margin on the primary button when Directions is hidden so it spans full width cleanly.
        int startMargin = hasDirections ? getResources().getDimensionPixelSize(R.dimen.space_4) : 0;
        ViewGroup.MarginLayoutParams lpH = (ViewGroup.MarginLayoutParams) getBinding().btnEventHeritage.getLayoutParams();
        lpH.setMarginStart(startMargin);
        getBinding().btnEventHeritage.setLayoutParams(lpH);
        ViewGroup.MarginLayoutParams lpM = (ViewGroup.MarginLayoutParams) getBinding().btnEventMemory.getLayoutParams();
        lpM.setMarginStart(startMargin);
        getBinding().btnEventMemory.setLayoutParams(lpM);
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
            open(web);
        }
    }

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
