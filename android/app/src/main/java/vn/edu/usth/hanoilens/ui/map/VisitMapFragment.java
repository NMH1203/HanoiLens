package vn.edu.usth.hanoilens.ui.map;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.osmdroid.config.Configuration;
import org.osmdroid.config.IConfigurationProvider;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polygon;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;
import vn.edu.usth.hanoilens.data.model.GeoPointDto;
import vn.edu.usth.hanoilens.data.model.HeritageDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.databinding.FragmentVisitMapBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.explore.HeritageExploreFragment;
import vn.edu.usth.hanoilens.viewmodel.VisitViewModel;

/**
 * P19, tab 2/5: visit map. Draws the heritage ring and landmark markers; the live position is shown by the
 * on-device location overlay only. Nothing about the user's position is sent to the backend, stored or logged.
 */
public class VisitMapFragment extends BaseFragment<FragmentVisitMapBinding> {

    private VisitViewModel viewModel;
    private MyLocationNewOverlay myLocation;
    private final List<Marker> landmarkMarkers = new ArrayList<>();
    private Polygon ring;
    private boolean centered;

    private final ActivityResultLauncher<String> locationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted && getView() != null) {
                    enableMyLocation();
                }
            });

    @Override
    protected FragmentVisitMapBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentVisitMapBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireParentFragment()).get(VisitViewModel.class);

        IConfigurationProvider config = Configuration.getInstance();
        config.setUserAgentValue(requireContext().getPackageName());
        File cache = new File(requireContext().getCacheDir(), "osmdroid");     // no storage permission needed
        config.setOsmdroidBasePath(cache);
        config.setOsmdroidTileCache(new File(cache, "tiles"));

        getBinding().mapVisit.setTileSource(TileSourceFactory.MAPNIK);
        getBinding().mapVisit.setMultiTouchControls(true);
        getBinding().mapVisit.getController().setZoom(17.0);

        viewModel.getHeritage().observe(getViewLifecycleOwner(), this::showHeritage);
        viewModel.getLandmarks().observe(getViewLifecycleOwner(), landmarks -> showLandmarks());
        viewModel.getVisit().observe(getViewLifecycleOwner(), visit -> showLandmarks());

        getBinding().btnVisitPause.setOnClickListener(v -> parent().showPauseDialog());
        getBinding().btnVisitFinishHere.setOnClickListener(v -> parent().showEndDialog());

        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            enableMyLocation();
        } else {
            locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION);   // map still works if denied
        }
    }

    private HeritageExploreFragment parent() {
        return (HeritageExploreFragment) requireParentFragment();
    }

    private void enableMyLocation() {
        if (myLocation != null) {
            return;
        }
        myLocation = new MyLocationNewOverlay(new GpsMyLocationProvider(requireContext()), getBinding().mapVisit);
        myLocation.enableMyLocation();
        getBinding().mapVisit.getOverlays().add(myLocation);
    }

    private void showHeritage(@Nullable HeritageDto heritage) {
        if (heritage == null || heritage.getGeofence() == null || heritage.getGeofence().getCenter() == null) {
            return;
        }
        GeoPointDto c = heritage.getGeofence().getCenter();
        GeoPoint center = new GeoPoint(c.getLatitude(), c.getLongitude());
        if (ring != null) {
            getBinding().mapVisit.getOverlays().remove(ring);
        }
        ring = new Polygon(getBinding().mapVisit);
        ring.setPoints(Polygon.pointsAsCircle(center, heritage.getGeofence().getRadiusMeters()));
        ring.getFillPaint().setColor(0x332D6A5C);
        ring.getOutlinePaint().setColor(0xFF2D6A5C);
        getBinding().mapVisit.getOverlays().add(0, ring);
        if (!centered) {
            getBinding().mapVisit.getController().setCenter(center);
            centered = true;
        }
        getBinding().mapVisit.invalidate();
    }

    private void showLandmarks() {
        if (getView() == null) {
            return;
        }
        for (Marker marker : landmarkMarkers) {
            getBinding().mapVisit.getOverlays().remove(marker);
        }
        landmarkMarkers.clear();

        List<LandmarkDto> landmarks = viewModel.getLandmarks().getValue();
        Set<String> unlocked = viewModel.getVisit().getValue() == null
                ? new HashSet<>() : viewModel.getVisit().getValue().unlockedLandmarkIds();
        if (landmarks != null) {
            for (LandmarkDto landmark : landmarks) {
                if (landmark.getPosition() == null) {
                    continue;
                }
                Marker marker = new Marker(getBinding().mapVisit);
                marker.setPosition(new GeoPoint(landmark.getPosition().getLatitude(),
                        landmark.getPosition().getLongitude()));
                marker.setTitle((unlocked.contains(landmark.getId()) ? "✓ " : "🔒 ") + landmark.getName());
                marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
                getBinding().mapVisit.getOverlays().add(marker);
                landmarkMarkers.add(marker);
            }
        }
        getBinding().mapVisit.invalidate();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getView() != null) {
            getBinding().mapVisit.onResume();
        }
    }

    @Override
    public void onPause() {
        if (getView() != null) {
            getBinding().mapVisit.onPause();
        }
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        if (myLocation != null) {
            myLocation.disableMyLocation();
            myLocation = null;
        }
        getBinding().mapVisit.onDetach();
        landmarkMarkers.clear();
        ring = null;
        super.onDestroyView();
    }
}
