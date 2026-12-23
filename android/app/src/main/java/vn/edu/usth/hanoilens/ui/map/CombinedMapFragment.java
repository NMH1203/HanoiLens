package vn.edu.usth.hanoilens.ui.map;

import android.view.LayoutInflater;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import java.util.HashSet;
import java.util.Set;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.data.model.DestinationDetailDto;
import vn.edu.usth.hanoilens.data.model.GeoPointDto;
import vn.edu.usth.hanoilens.data.repository.DestinationRepository;
import vn.edu.usth.hanoilens.databinding.FragmentCombinedMapBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.explore.HeritagePreviewFragment;
import vn.edu.usth.hanoilens.viewmodel.ExploreViewModel;

public class CombinedMapFragment extends BaseFragment<FragmentCombinedMapBinding> {

    private final Set<String> requestedDestinations = new HashSet<>();
    private ExploreViewModel viewModel;
    private DestinationRepository repository;

    @Override
    protected FragmentCombinedMapBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentCombinedMapBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(ExploreViewModel.class);
        repository = new DestinationRepository(requireContext());

        getBinding().mapCity.setPlaceClickListener(place -> {
            Bundle args = new Bundle();
            args.putString(HeritagePreviewFragment.ARG_DESTINATION_ID, place.id);
            NavHostFragment.findNavController(this).navigate(R.id.action_map_to_heritage_preview, args);
        });
        viewModel.getDestinations().observe(getViewLifecycleOwner(), destinations -> {
            if (destinations == null) return;
            for (DestinationEntity destination : destinations) loadMapPin(destination);
        });
        viewModel.refreshDestinations();
    }

    private void loadMapPin(@NonNull DestinationEntity destination) {
        if (!requestedDestinations.add(destination.getId())) return;
        repository.loadDetail(destination.getId(), new DestinationRepository.DetailCallback() {
            @Override
            public void onSuccess(DestinationDetailDto detail) {
                if (getView() == null || detail.getGeofence() == null || detail.getGeofence().getCenter() == null) return;
                GeoPointDto center = detail.getGeofence().getCenter();
                getBinding().mapCity.addPlace(new OsmMapView.Place(destination.getId(), destination.getName(),
                        destination.getDistrict(), center.getLatitude(), center.getLongitude(), true),
                        ContextCompat.getColor(requireContext(), R.color.primary));
            }

            @Override
            public void onError(boolean notFound) {
                // Keep the basemap usable if a destination was removed or is temporarily unavailable.
            }
        });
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
