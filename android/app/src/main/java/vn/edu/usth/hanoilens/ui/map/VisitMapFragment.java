package vn.edu.usth.hanoilens.ui.map;

import android.Manifest;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import com.google.android.material.chip.Chip;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polygon;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.GeoPointDto;
import vn.edu.usth.hanoilens.data.model.HeritageDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.databinding.FragmentVisitMapBinding;
import vn.edu.usth.hanoilens.ui.ai.LandmarkInfoFragment;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.explore.HeritageExploreFragment;
import vn.edu.usth.hanoilens.viewmodel.VisitViewModel;

/**
 * P19, tab 2/5: visit map. Draws the heritage ring and labelled sub-landmark pins with quick-jump chips
 * so users can walk to each sub-landmark inside the heritage. Live GPS stays strictly on-device.
 */
public class VisitMapFragment extends BaseFragment<FragmentVisitMapBinding> {

    private VisitViewModel viewModel;
    private MyLocationNewOverlay myLocation;
    private final List<Marker> landmarkMarkers = new ArrayList<>();
    private Polygon ring;
    private boolean fittedBounds;
    @Nullable private String selectedLandmarkId;

    private final ActivityResultLauncher<String> locationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted && getView() != null) {
                    enableMyLocation();
                }
            });

    @Override
    protected FragmentVisitMapBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        HanoiTileSource.configure(requireContext());
        return FragmentVisitMapBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireParentFragment()).get(VisitViewModel.class);

        ViewCompat.setOnApplyWindowInsetsListener(getBinding().scrollVisitLandmarkChips, (bar, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.statusBars());
            int baseTop = (int) (12 * getResources().getDisplayMetrics().density);
            bar.setPadding(bar.getPaddingLeft(), baseTop + sys.top, bar.getPaddingRight(), bar.getPaddingBottom());
            return insets;
        });

        getBinding().mapVisit.setTileSource(HanoiTileSource.OSM);
        getBinding().mapVisit.setMultiTouchControls(true);
        getBinding().mapVisit.setTilesScaledToDpi(true);
        getBinding().mapVisit.getController().setZoom(16.8);
        MapTileStyler.apply(getBinding().mapVisit);

        viewModel.getHeritage().observe(getViewLifecycleOwner(), this::showHeritage);
        viewModel.getLandmarks().observe(getViewLifecycleOwner(), landmarks -> showLandmarks());
        viewModel.getVisit().observe(getViewLifecycleOwner(), visit -> showLandmarks());

        getBinding().btnVisitPause.setOnClickListener(v -> parent().showPauseDialog());
        getBinding().btnVisitFinishHere.setOnClickListener(v -> parent().showEndDialog());
        getBinding().btnMapLandmarkClose.setOnClickListener(v -> {
            selectedLandmarkId = null;
            getBinding().cardVisitLandmarkFocus.setVisibility(View.GONE);
            showLandmarks();
        });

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
        ring.getFillPaint().setColor(0x282D6A5C);
        ring.getOutlinePaint().setColor(0xFF2D6A5C);
        ring.getOutlinePaint().setStrokeWidth(3f);
        getBinding().mapVisit.getOverlays().add(0, ring);
        if (!fittedBounds) {
            getBinding().mapVisit.getController().setCenter(center);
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

        List<LandmarkDto> positioned = new ArrayList<>();
        LandmarkDto selectedLandmark = null;
        Marker selectedMarker = null;
        if (landmarks != null) {
            for (LandmarkDto landmark : landmarks) {
                if (landmark.getPosition() == null) {
                    continue;
                }
                positioned.add(landmark);
                boolean isUnlocked = unlocked.contains(landmark.getId());
                boolean isSelected = selectedLandmarkId != null && selectedLandmarkId.equals(landmark.getId());
                if (isSelected) {
                    selectedLandmark = landmark;
                }
                Marker marker = new Marker(getBinding().mapVisit);
                marker.setPosition(new GeoPoint(
                        landmark.getPosition().getLatitude(),
                        landmark.getPosition().getLongitude()));
                marker.setTitle(landmark.getName());
                marker.setInfoWindow(null); // Use our richer bottom focus card instead of default osmdroid bubble.
                LandmarkPinDrawable icon = createLandmarkPin(landmark.getName(), isUnlocked, isSelected);
                marker.setIcon(icon);
                // Anchor the circle center directly on the landmark coordinate, matching OsmMapView.
                marker.setAnchor(Marker.ANCHOR_CENTER, icon.anchorY());
                marker.setOnMarkerClickListener((m, mapView) -> {
                    selectLandmark(landmark, true);
                    return true;
                });
                if (isSelected) {
                    selectedMarker = marker;
                } else {
                    getBinding().mapVisit.getOverlays().add(marker);
                    landmarkMarkers.add(marker);
                }
            }
        }
        // Add selected marker last so it always renders on top of nearby sub-landmarks.
        if (selectedMarker != null) {
            getBinding().mapVisit.getOverlays().add(selectedMarker);
            landmarkMarkers.add(selectedMarker);
        }

        renderChips(positioned, unlocked);
        renderFocusCard(selectedLandmark, selectedLandmark != null && unlocked.contains(selectedLandmark.getId()));

        if (!fittedBounds && !positioned.isEmpty()) {
            fittedBounds = true;
            fitAllPoints(positioned);
        }
        getBinding().mapVisit.invalidate();
    }

    private void renderChips(@NonNull List<LandmarkDto> positioned, @NonNull Set<String> unlocked) {
        if (positioned.isEmpty()) {
            getBinding().scrollVisitLandmarkChips.setVisibility(View.GONE);
            return;
        }
        getBinding().scrollVisitLandmarkChips.setVisibility(View.VISIBLE);
        getBinding().chipGroupVisitLandmarks.removeAllViews();

        int bgSurface = ContextCompat.getColor(requireContext(), R.color.surface_container_low);
        int textSurface = ContextCompat.getColor(requireContext(), R.color.on_surface);
        int bgSelected = ContextCompat.getColor(requireContext(), R.color.primary);
        int textSelected = ContextCompat.getColor(requireContext(), R.color.on_primary);
        int bgUnlocked = ContextCompat.getColor(requireContext(), R.color.secondary_container);
        int textUnlocked = ContextCompat.getColor(requireContext(), R.color.on_secondary_container);
        int strokeColor = ContextCompat.getColor(requireContext(), R.color.outline_variant);

        Chip allChip = createChip(
                getString(R.string.visit_map_all_points, unlocked.size(), positioned.size()),
                selectedLandmarkId == null ? bgSelected : bgSurface,
                selectedLandmarkId == null ? textSelected : textSurface,
                strokeColor);
        allChip.setOnClickListener(v -> {
            selectedLandmarkId = null;
            getBinding().cardVisitLandmarkFocus.setVisibility(View.GONE);
            fitAllPoints(positioned);
            showLandmarks();
        });
        getBinding().chipGroupVisitLandmarks.addView(allChip);

        for (LandmarkDto landmark : positioned) {
            boolean isUnlocked = unlocked.contains(landmark.getId());
            boolean isSelected = selectedLandmarkId != null && selectedLandmarkId.equals(landmark.getId());
            int bg = isSelected ? bgSelected : (isUnlocked ? bgUnlocked : bgSurface);
            int fg = isSelected ? textSelected : (isUnlocked ? textUnlocked : textSurface);
            String label = (isUnlocked ? "✓ " : "") + landmark.getName();
            Chip chip = createChip(label, bg, fg, strokeColor);
            chip.setOnClickListener(v -> selectLandmark(landmark, true));
            getBinding().chipGroupVisitLandmarks.addView(chip);
        }
    }

    @NonNull
    private Chip createChip(@NonNull String text, int bgColor, int textColor, int strokeColor) {
        Chip chip = new Chip(requireContext());
        chip.setText(text);
        chip.setCheckable(false);
        chip.setChipBackgroundColor(ColorStateList.valueOf(bgColor));
        chip.setTextColor(textColor);
        chip.setChipStrokeColor(ColorStateList.valueOf(strokeColor));
        chip.setChipStrokeWidth(getResources().getDisplayMetrics().density);
        chip.setElevation(4f * getResources().getDisplayMetrics().density);
        chip.setEnsureMinTouchTargetSize(false);
        return chip;
    }

    private void selectLandmark(@NonNull LandmarkDto landmark, boolean animate) {
        selectedLandmarkId = landmark.getId();
        if (animate && landmark.getPosition() != null) {
            GeoPoint target = new GeoPoint(
                    landmark.getPosition().getLatitude(),
                    landmark.getPosition().getLongitude());
            double targetZoom = Math.max(getBinding().mapVisit.getZoomLevelDouble(), 18.4);
            getBinding().mapVisit.getController().animateTo(target, targetZoom, 350L);
        }
        showLandmarks();
    }

    private void renderFocusCard(@Nullable LandmarkDto landmark, boolean isUnlocked) {
        if (landmark == null) {
            getBinding().cardVisitLandmarkFocus.setVisibility(View.GONE);
            return;
        }
        getBinding().cardVisitLandmarkFocus.setVisibility(View.VISIBLE);
        getBinding().tvMapLandmarkName.setText(landmark.getName());

        String status = getString(isUnlocked
                ? R.string.visit_flow_landmark_unlocked
                : R.string.visit_flow_landmark_locked);
        String distanceText = formatDistance(landmark.getPosition());
        getBinding().tvMapLandmarkMeta.setText(
                distanceText != null ? distanceText + " · " + status : status);

        if (isUnlocked) {
            getBinding().btnMapLandmarkAction.setText(R.string.visit_map_view_info);
            getBinding().btnMapLandmarkAction.setIconResource(R.drawable.ic_info);
            getBinding().btnMapLandmarkAction.setOnClickListener(v -> openLandmarkInfo(landmark));
        } else {
            getBinding().btnMapLandmarkAction.setText(R.string.visit_map_open_camera);
            getBinding().btnMapLandmarkAction.setIconResource(R.drawable.ic_photo_camera);
            getBinding().btnMapLandmarkAction.setOnClickListener(v ->
                    parent().selectTab(HeritageExploreFragment.TAB_CAMERA));
        }
    }

    private void openLandmarkInfo(@NonNull LandmarkDto landmark) {
        VisitDetailDto visit = viewModel.getVisit().getValue();
        String destinationId = visit != null && visit.getDestination() != null && visit.getDestination().getId() != null
                ? visit.getDestination().getId() : landmark.getDestinationId();
        String destinationName = visit != null && visit.getDestination() != null && visit.getDestination().getName() != null
                ? visit.getDestination().getName() : "";
        Bundle args = new Bundle();
        args.putString(LandmarkInfoFragment.ARG_LANDMARK_ID, landmark.getId());
        args.putString(LandmarkInfoFragment.ARG_DESTINATION_ID, destinationId);
        args.putString(LandmarkInfoFragment.ARG_DESTINATION_NAME, destinationName);
        NavHostFragment.findNavController(this).navigate(R.id.nav_landmark_info, args);
    }

    @Nullable
    private String formatDistance(@Nullable GeoPointDto target) {
        if (target == null || myLocation == null) {
            return null;
        }
        GeoPoint current = myLocation.getMyLocation();
        if (current == null) {
            return null;
        }
        float[] results = new float[1];
        Location.distanceBetween(
                current.getLatitude(), current.getLongitude(),
                target.getLatitude(), target.getLongitude(), results);
        int meters = Math.round(results[0]);
        if (meters < 1000) {
            return getString(R.string.visit_map_landmark_distance_m, Math.max(1, meters));
        }
        return getString(R.string.visit_map_landmark_distance_km, meters / 1000.0);
    }

    private void fitAllPoints(@NonNull List<LandmarkDto> positioned) {
        if (positioned.size() == 1) {
            GeoPointDto p = positioned.get(0).getPosition();
            getBinding().mapVisit.getController().setZoom(17.5);
            getBinding().mapVisit.getController().animateTo(new GeoPoint(p.getLatitude(), p.getLongitude()));
            return;
        }
        double minLat = Double.MAX_VALUE;
        double maxLat = -Double.MAX_VALUE;
        double minLon = Double.MAX_VALUE;
        double maxLon = -Double.MAX_VALUE;
        for (LandmarkDto lm : positioned) {
            GeoPointDto p = lm.getPosition();
            minLat = Math.min(minLat, p.getLatitude());
            maxLat = Math.max(maxLat, p.getLatitude());
            minLon = Math.min(minLon, p.getLongitude());
            maxLon = Math.max(maxLon, p.getLongitude());
        }
        double latPad = Math.max(0.0008, (maxLat - minLat) * 0.28);
        double lonPad = Math.max(0.0008, (maxLon - minLon) * 0.28);
        BoundingBox box = new BoundingBox(maxLat + latPad, maxLon + lonPad, minLat - latPad, minLon - lonPad);
        getBinding().mapVisit.post(() -> {
            if (getView() != null) {
                getBinding().mapVisit.zoomToBoundingBox(box, true, 64);
            }
        });
    }

    /** Builds the same round icon + white label pill pin style used on the city map (OsmMapView). */
    @NonNull
    private LandmarkPinDrawable createLandmarkPin(@Nullable String rawName, boolean unlocked, boolean selected) {
        int fillColor = (selected || unlocked)
                ? ContextCompat.getColor(requireContext(), R.color.map_pin_selected)
                : ContextCompat.getColor(requireContext(), R.color.map_pin);
        return new LandmarkPinDrawable(
                fillColor,
                rawName == null ? "" : rawName.trim(),
                unlocked,
                selected,
                getResources().getDisplayMetrics().density);
    }

    /** Round icon with the sub-landmark name in a white pill underneath, matching OsmMapView.PlacePinDrawable. */
    private static final class LandmarkPinDrawable extends Drawable {
        private final float circleSize;
        private final float pillTop;
        private final float totalHeight;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int fillColor;
        private final boolean unlocked;
        private final boolean selected;
        private final String label;
        private final float density;
        private final float width;

        LandmarkPinDrawable(int color, @NonNull String name, boolean unlocked, boolean selected, float density) {
            this.fillColor = color;
            this.unlocked = unlocked;
            this.selected = selected;
            this.density = density;
            this.circleSize = selected ? 44f : 38f;
            this.pillTop = circleSize + 3f;
            this.totalHeight = pillTop + 21f;

            String shortName = name.split(" - ")[0];
            int maxChars = selected ? 24 : 18;
            this.label = shortName.length() > maxChars ? shortName.substring(0, maxChars - 1).trim() + "…" : shortName;
            paint.setTextSize(selected ? 12.5f : 11.5f);
            paint.setFakeBoldText(true);
            this.width = Math.max(circleSize, paint.measureText(label) + 18f);
        }

        float anchorY() {
            return (circleSize / 2f) / totalHeight;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            android.graphics.Rect bounds = getBounds();
            canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.scale(density, density);
            float center = width / 2f;

            // White rounded pill label below the circular pin.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xF5FFFFFF);
            canvas.drawRoundRect(0f, pillTop, width, totalHeight, 10f, 10f, paint);
            paint.setColor(0xFF2B2620);
            paint.setTextSize(selected ? 12.5f : 11.5f);
            paint.setFakeBoldText(true);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(label, center, pillTop + 14.5f, paint);

            // Circular icon badge centered above the pill.
            canvas.translate(center - circleSize / 2f, 0f);
            float half = circleSize / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(half, half, half, paint);
            paint.setColor(fillColor);
            canvas.drawCircle(half, half, half - 2f, paint);

            // Scale the 40x40 vector icon cleanly into the circle.
            float iconScale = circleSize / 40f;
            canvas.scale(iconScale, iconScale);
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(2.2f);
            if (unlocked) {
                Path check = new Path();
                check.moveTo(12.5f, 20.5f);
                check.lineTo(17.5f, 25.5f);
                check.lineTo(28f, 14.5f);
                canvas.drawPath(check, paint);
            } else {
                // Heritage monument / temple glyph matching OsmMapView.
                Path roof = new Path();
                roof.moveTo(10f, 16f);
                roof.lineTo(20f, 10f);
                roof.lineTo(30f, 16f);
                roof.close();
                canvas.drawPath(roof, paint);
                for (int x = 13; x <= 27; x += 7) {
                    canvas.drawLine(x, 19f, x, 26f, paint);
                }
                canvas.drawLine(10f, 29f, 30f, 29f, paint);
            }
            canvas.restore();
        }

        @Override
        public int getIntrinsicWidth() {
            return Math.round(width * density);
        }

        @Override
        public int getIntrinsicHeight() {
            return Math.round(totalHeight * density);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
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
