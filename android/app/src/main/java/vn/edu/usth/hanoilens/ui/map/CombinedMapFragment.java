package vn.edu.usth.hanoilens.ui.map;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import com.bumptech.glide.Glide;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.data.model.DestinationDetailDto;
import vn.edu.usth.hanoilens.data.model.EventDto;
import vn.edu.usth.hanoilens.data.model.GeoPointDto;
import vn.edu.usth.hanoilens.data.repository.DestinationRepository;
import vn.edu.usth.hanoilens.data.repository.EventRepository;
import vn.edu.usth.hanoilens.databinding.FragmentCombinedMapBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.events.EventDetailFragment;
import vn.edu.usth.hanoilens.ui.explore.HeritagePreviewFragment;
import vn.edu.usth.hanoilens.viewmodel.ExploreViewModel;

/** P09 city map: heritage and event pins, name search, layer filters and a card for the tapped pin. */
public class CombinedMapFragment extends BaseFragment<FragmentCombinedMapBinding> {

    private final Set<String> requestedDestinations = new HashSet<>();
    private final Map<String, OsmMapView.Place> heritages = new LinkedHashMap<>();
    private final Map<String, OsmMapView.Place> events = new LinkedHashMap<>();
    private final Map<String, String> coverUrls = new LinkedHashMap<>();
    private DestinationRepository repository;
    private String query = "";

    @Override
    protected FragmentCombinedMapBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentCombinedMapBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ExploreViewModel viewModel = new ViewModelProvider(this).get(ExploreViewModel.class);
        repository = new DestinationRepository(requireContext());

        getBinding().mapCity.setAttributionBottomInset(
                Math.round(96 * getResources().getDisplayMetrics().density));
        getBinding().mapCity.setPlaceClickListener(this::showCard);
        getBinding().chipMapHeritage.setOnCheckedChangeListener((chip, checked) -> renderPins());
        getBinding().chipMapEvents.setOnCheckedChangeListener((chip, checked) -> renderPins());
        getBinding().etMapSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                renderPins();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        viewModel.getDestinations().observe(getViewLifecycleOwner(), destinations -> {
            if (destinations == null) return;
            for (DestinationEntity destination : destinations) loadHeritagePin(destination);
        });
        viewModel.refreshDestinations();
        loadEventPins();
        renderPins();
    }

    private void loadHeritagePin(@NonNull DestinationEntity destination) {
        if (!requestedDestinations.add(destination.getId())) return;
        repository.loadDetail(destination.getId(), new DestinationRepository.DetailCallback() {
            @Override
            public void onSuccess(DestinationDetailDto detail) {
                if (getView() == null || detail.getGeofence() == null || detail.getGeofence().getCenter() == null) return;
                GeoPointDto center = detail.getGeofence().getCenter();
                coverUrls.put(destination.getId(), destination.getCoverImageUrl());
                heritages.put(destination.getId(), new OsmMapView.Place(destination.getId(), destination.getName(),
                        destination.getDistrict(), center.getLatitude(), center.getLongitude(), true));
                renderPins();
            }

            @Override
            public void onError(boolean notFound) {
                // Keep the basemap usable; allow a retry the next time the list updates.
                requestedDestinations.remove(destination.getId());
            }
        });
    }

    private void loadEventPins() {
        new EventRepository(requireContext()).getEvents(null, 50, new EventRepository.Result<EventRepository.Page>() {
            @Override
            public void onSuccess(EventRepository.Page page) {
                if (getView() == null) return;
                for (EventDto event : page.items) {
                    EventDto.Venue venue = event.getVenue();
                    if (event.isEnded() || venue == null || venue.getPosition() == null) continue;
                    events.put(event.getId(), new OsmMapView.Place(event.getId(), event.getTitle(), venue.getName(),
                            venue.getPosition().getLatitude(), venue.getPosition().getLongitude(), false));
                }
                renderPins();
            }

            @Override
            public void onError(String code) {
                // Heritage pins and the basemap stay usable without events.
            }
        });
    }

    private void renderPins() {
        if (getView() == null) return;
        getBinding().mapCity.clearPlaces();
        getBinding().cardMapPlace.setVisibility(View.GONE);
        if (getBinding().chipMapHeritage.isChecked()) addMatching(heritages, R.color.primary);
        if (getBinding().chipMapEvents.isChecked()) addMatching(events, R.color.tertiary);
    }

    private void addMatching(Map<String, OsmMapView.Place> places, int colorRes) {
        int color = ContextCompat.getColor(requireContext(), colorRes);
        for (OsmMapView.Place place : places.values()) {
            if (place.name.toLowerCase(Locale.ROOT).contains(query)) getBinding().mapCity.addPlace(place, color);
        }
    }

    private void showCard(@NonNull OsmMapView.Place place) {
        boolean heritage = place.landmark;
        getBinding().tvMapPlaceName.setText(place.name);
        getBinding().tvMapPlaceMeta.setText(place.description);
        Glide.with(getBinding().ivMapPlace).load(heritage ? coverUrls.get(place.id) : null).into(getBinding().ivMapPlace);
        getBinding().ivMapPlace.setVisibility(heritage ? View.VISIBLE : View.GONE);
        getBinding().btnMapPlaceDetail.setOnClickListener(v -> {
            Bundle args = new Bundle();
            args.putString(heritage ? HeritagePreviewFragment.ARG_DESTINATION_ID : EventDetailFragment.ARG_EVENT_ID,
                    place.id);
            NavHostFragment.findNavController(this)
                    .navigate(heritage ? R.id.action_map_to_heritage_preview : R.id.nav_event_detail, args);
        });
        getBinding().cardMapPlace.setVisibility(View.VISIBLE);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getView() != null) getBinding().mapCity.onResume();
    }

    @Override
    public void onPause() {
        if (getView() != null) getBinding().mapCity.onPause();
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        if (getView() != null) getBinding().mapCity.onDetach();
        requestedDestinations.clear();
        super.onDestroyView();
    }
}
