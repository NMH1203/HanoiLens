package vn.edu.usth.hanoilens.ui.map;

import android.Manifest;
import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import com.bumptech.glide.Glide;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.data.local.OfflineDestinationCatalog;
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

    /** Planned pilot heritage sites shown on the city map (Hoàng thành, Hồ Gươm, Văn Miếu). */
    private static final Set<String> PLANNED_MAP_SLUGS = new HashSet<>(Arrays.asList(
            "hoang-thanh-thang-long",
            "ho-hoan-kiem-den-ngoc-son",
            "van-mieu-quoc-tu-giam"
    ));

    private final Set<String> requestedDestinations = new HashSet<>();
    private final Map<String, OsmMapView.Place> heritages = new LinkedHashMap<>();
    private final Map<String, OsmMapView.Place> events = new LinkedHashMap<>();
    private final Map<String, String> coverUrls = new LinkedHashMap<>();
    private DestinationRepository repository;
    private String query = "";
    /** True while the user is typing; picking a result closes the list until the text changes again. */
    private boolean resultsOpen;
    private final ActivityResultLauncher<String[]> locationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), granted -> {
                if (getView() != null && granted.containsValue(Boolean.TRUE)) getBinding().mapCity.showCurrentLocation();
            });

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
        getBinding().chipMapHeritage.setOnCheckedChangeListener((chip, checked) -> onFilterChanged());
        getBinding().chipMapEvents.setOnCheckedChangeListener((chip, checked) -> onFilterChanged());
        // Asks for permission only when needed; showCurrentLocation() does nothing without it.
        getBinding().fabMapMyLocation.setOnClickListener(v -> locationPermission.launch(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}));
        getBinding().etMapSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = normalize(s.toString());
                resultsOpen = !query.isEmpty();
                onFilterChanged();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        // Built-in planned sites first, so there are pins even when the backend cannot be reached.
        for (DestinationEntity destination : OfflineDestinationCatalog.all()) {
            if (isPlannedOnMap(destination)) addKnownPosition(destination);
        }
        viewModel.getDestinations().observe(getViewLifecycleOwner(), destinations -> {
            if (destinations == null) return;
            for (DestinationEntity destination : destinations) {
                if (!isPlannedOnMap(destination)) continue;
                addKnownPosition(destination);
                loadHeritagePin(destination);
            }
            renderPins();
        });
        viewModel.refreshDestinations();
        loadEventPins();
        renderPins();
    }

    private static boolean isPlannedOnMap(@NonNull DestinationEntity destination) {
        String slug = destination.getSlug();
        return slug != null && PLANNED_MAP_SLUGS.contains(slug);
    }

    /** Uses the position shipped with the app; the geofence centre from the API replaces it when it arrives. */
    private void addKnownPosition(@NonNull DestinationEntity destination) {
        OfflineDestinationCatalog.MapPosition position =
                OfflineDestinationCatalog.mapPosition(destination.getSlug());
        if (position == null || heritages.containsKey(keyOf(destination))) return;
        putHeritage(destination, position.latitude, position.longitude);
    }

    /** Slug first, so a built-in site and the same site from the API never become two pins. */
    private static String keyOf(@NonNull DestinationEntity destination) {
        return destination.getSlug() != null ? destination.getSlug() : destination.getId();
    }

    private void putHeritage(@NonNull DestinationEntity destination, double latitude, double longitude) {
        coverUrls.put(destination.getId(), destination.getCoverImageUrl());
        heritages.put(keyOf(destination), new OsmMapView.Place(destination.getId(), destination.getName(),
                destination.getDistrict(), latitude, longitude, true));
    }

    private void loadHeritagePin(@NonNull DestinationEntity destination) {
        if (!requestedDestinations.add(destination.getId())) return;
        repository.loadDetail(destination.getId(), new DestinationRepository.DetailCallback() {
            @Override
            public void onSuccess(DestinationDetailDto detail) {
                if (getView() == null || detail.getGeofence() == null || detail.getGeofence().getCenter() == null) return;
                GeoPointDto center = detail.getGeofence().getCenter();
                putHeritage(destination, center.getLatitude(), center.getLongitude());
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
        if (getBinding().chipMapHeritage.isChecked()) addMatching(heritages, R.color.map_pin);
        if (getBinding().chipMapEvents.isChecked()) addMatching(events, R.color.map_pin_event);
    }

    private void addMatching(Map<String, OsmMapView.Place> places, int colorRes) {
        int color = ContextCompat.getColor(requireContext(), colorRes);
        for (OsmMapView.Place place : places.values()) {
            if (matches(place)) getBinding().mapCity.addPlace(place, color);
        }
    }

    private boolean matches(@NonNull OsmMapView.Place place) {
        return normalize(place.name).contains(query) || normalize(place.description).contains(query);
    }

    /** Lower case without Vietnamese accents, so "chua" also finds "Chùa". */
    private static String normalize(@NonNull String value) {
        return Normalizer.normalize(value.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replace('đ', 'd');
    }

    private void onFilterChanged() {
        hideCard();
        renderPins();
        renderResults();
    }

    private void hideCard() {
        getBinding().cardMapPlace.setVisibility(View.GONE);
        getBinding().mapCity.setSelectedPlace(null);
        getBinding().fabMapMyLocation.show();
    }

    private void renderResults() {
        getBinding().layoutMapResults.removeAllViews();
        getBinding().cardMapResults.setVisibility(resultsOpen ? View.VISIBLE : View.GONE);
        if (!resultsOpen) return;
        if (getBinding().chipMapHeritage.isChecked()) addResults(heritages);
        if (getBinding().chipMapEvents.isChecked()) addResults(events);
        if (getBinding().layoutMapResults.getChildCount() == 0) {
            addRow(getString(R.string.map_search_empty));
        }
    }

    private void addResults(Map<String, OsmMapView.Place> places) {
        for (OsmMapView.Place place : places.values()) {
            if (getBinding().layoutMapResults.getChildCount() >= 5) return;
            if (!matches(place)) continue;
            addRow(place.name + "\n" + place.description).setOnClickListener(v -> {
                resultsOpen = false;
                renderResults();
                InputMethodManager keyboard = (InputMethodManager)
                        requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                if (keyboard != null) keyboard.hideSoftInputFromWindow(v.getWindowToken(), 0);
                getBinding().mapCity.centerOn(place.latitude, place.longitude, 16.0);
                showCard(place);
            });
        }
    }

    private TextView addRow(@NonNull String text) {
        TextView row = new TextView(requireContext());
        int horizontal = Math.round(16 * getResources().getDisplayMetrics().density);
        int vertical = Math.round(10 * getResources().getDisplayMetrics().density);
        row.setPadding(horizontal, vertical, horizontal, vertical);
        row.setText(text);
        row.setTextColor(ContextCompat.getColor(requireContext(), R.color.map_ink));
        getBinding().layoutMapResults.addView(row, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void showCard(@NonNull OsmMapView.Place place) {
        getBinding().mapCity.setSelectedPlace(place.id);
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
        getBinding().fabMapMyLocation.hide();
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
