package vn.edu.usth.hanoilens.ui.map;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.util.AttributeSet;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polygon;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;
import java.util.ArrayList;
import java.util.List;

/** Shared OSM canvas for the city map, visit map and heritage preview. */
public final class OsmMapView extends FrameLayout {

    public interface PlaceClickListener {
        void onPlaceClicked(@NonNull Place place);
    }

    public static final class Place {
        public final String id;
        public final String name;
        public final String description;
        public final double latitude;
        public final double longitude;
        public final boolean landmark;

        public Place(@NonNull String id, @NonNull String name, @Nullable String description,
                     double latitude, double longitude, boolean landmark) {
            this.id = id;
            this.name = name;
            this.description = description == null ? "" : description;
            this.latitude = latitude;
            this.longitude = longitude;
            this.landmark = landmark;
        }
    }

    private final MapView mapView;
    private final MyLocationNewOverlay myLocationOverlay;
    private final List<org.osmdroid.views.overlay.Overlay> placeOverlays = new ArrayList<>();
    private PlaceClickListener placeClickListener;
    private String selectedId;
    private final TextView attribution;

    public OsmMapView(@NonNull Context context) {
        this(context, null);
    }

    public OsmMapView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public OsmMapView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        HanoiTileSource.configure(context);
        mapView = new MapView(context);
        mapView.setTileSource(HanoiTileSource.OSM);
        mapView.setMultiTouchControls(true);
        mapView.setTilesScaledToDpi(true);
        mapView.setMinZoomLevel(10.0);
        mapView.setMaxZoomLevel(19.0);
        mapView.getController().setZoom(13.0);
        mapView.getController().setCenter(new GeoPoint(21.0285, 105.8542));
        addView(mapView, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        myLocationOverlay = new MyLocationNewOverlay(new GpsMyLocationProvider(context), mapView);
        mapView.getOverlays().add(myLocationOverlay);

        attribution = new TextView(context);
        attribution.setText("© OpenStreetMap contributors");
        attribution.setTextColor(Color.rgb(55, 54, 50));
        attribution.setTextSize(10);
        attribution.setSingleLine(true);
        attribution.setBackgroundColor(0xDFFFFFFF);
        int horizontal = dp(6);
        int vertical = dp(3);
        attribution.setPadding(horizontal, vertical, horizontal, vertical);
        FrameLayout.LayoutParams attributionParams = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM | android.view.Gravity.RIGHT);
        attributionParams.setMargins(0, 0, dp(6), dp(6));
        addView(attribution, attributionParams);

        MapTileStyler.apply(mapView);
    }

    /** Keeps the OSM credit visible above anything drawn over the bottom of the map. */
    public void setAttributionBottomInset(int pixels) {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) attribution.getLayoutParams();
        params.bottomMargin = pixels + dp(6);
        attribution.setLayoutParams(params);
    }

    public void setPlaceClickListener(@Nullable PlaceClickListener listener) {
        placeClickListener = listener;
    }

    /** Adds a public heritage/landmark pin. The selected map coordinate is never uploaded. */
    public void addPlace(@NonNull Place place, int color) {
        addPlace(place, color, false);
    }

    /** Adds a public place pin and, for the on-site visit map, keeps its name visible beside the marker. */
    public void addPlace(@NonNull Place place, int color, boolean showLabel) {
        Marker marker = new Marker(mapView);
        marker.setPosition(new GeoPoint(place.latitude, place.longitude));
        marker.setTitle(place.name);
        marker.setSnippet(place.description);
        marker.setRelatedObject(new Object[]{place, color});
        applyIcon(marker);
        marker.setOnMarkerClickListener((clicked, map) -> {
            setSelectedPlace(place.id);
            if (placeClickListener != null) placeClickListener.onPlaceClicked(place);
            return true;
        });
        mapView.getOverlays().add(marker);
        placeOverlays.add(marker);
        if (showLabel) mapView.post(marker::showInfoWindow);
        mapView.invalidate();
    }

    /** Turns the chosen pin green; pass null to clear the choice. */
    public void setSelectedPlace(@Nullable String id) {
        selectedId = id;
        for (org.osmdroid.views.overlay.Overlay overlay : placeOverlays) {
            if (overlay instanceof Marker) applyIcon((Marker) overlay);
        }
        mapView.invalidate();
    }

    private void applyIcon(Marker marker) {
        Object[] data = (Object[]) marker.getRelatedObject();
        Place place = (Place) data[0];
        int color = place.id.equals(selectedId)
                ? ContextCompat.getColor(getContext(), vn.edu.usth.hanoilens.R.color.map_pin_selected)
                : (Integer) data[1];
        PlacePinDrawable icon = new PlacePinDrawable(color, place.name, place.landmark,
                getResources().getDisplayMetrics().density);
        marker.setIcon(icon);
        // The centre of the circle, not of circle plus label, sits on the coordinate.
        marker.setAnchor(Marker.ANCHOR_CENTER, icon.anchorY());
    }

    public void clearPlaces() {
        mapView.getOverlays().removeAll(placeOverlays);
        placeOverlays.clear();
        mapView.invalidate();
    }

    /** Draws a public heritage radius only. This overlay contains no device coordinates. */
    public void showGeofence(double latitude, double longitude, int radiusMeters, int color) {
        Polygon circle = new Polygon(mapView);
        circle.setPoints(Polygon.pointsAsCircle(new GeoPoint(latitude, longitude), Math.max(20, radiusMeters)));
        circle.setFillColor(ColorUtils.setAlphaComponent(color, 41));
        circle.setStrokeColor(ColorUtils.setAlphaComponent(color, 190));
        circle.setStrokeWidth(dp(2));
        mapView.getOverlays().add(0, circle);
        placeOverlays.add(circle);
        mapView.invalidate();
    }

    public void centerOn(double latitude, double longitude, double zoom) {
        mapView.getController().setZoom(zoom);
        mapView.getController().animateTo(new GeoPoint(latitude, longitude));
    }

    /** Starts the system location overlay only after the fragment has received location permission. */
    public void showCurrentLocation() {
        if (!hasLocationPermission()) return;
        myLocationOverlay.enableMyLocation();
        if (myLocationOverlay.getMyLocation() != null) {
            centerOn(myLocationOverlay.getMyLocation().getLatitude(), myLocationOverlay.getMyLocation().getLongitude(), 16.0);
        } else {
            myLocationOverlay.runOnFirstFix(() -> {
                GeoPoint fix = myLocationOverlay.getMyLocation();
                if (fix != null) mapView.post(() -> centerOn(fix.getLatitude(), fix.getLongitude(), 16.0));
            });
        }
    }

    public void stopCurrentLocation() {
        myLocationOverlay.disableMyLocation();
    }

    public void onResume() {
        mapView.onResume();
        if (hasLocationPermission()) myLocationOverlay.enableMyLocation();
    }

    public void onPause() {
        myLocationOverlay.disableMyLocation();
        mapView.onPause();
    }

    public void onDetach() {
        myLocationOverlay.disableMyLocation();
        mapView.onDetach();
    }

    private boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(getContext(), Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(getContext(), Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** Round icon with the place name in a white pill underneath, as in the Figma map screens. */
    private static final class PlacePinDrawable extends Drawable {
        private static final float CIRCLE = 40f;
        private static final float HEIGHT = 64f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int fillColor;
        private final boolean heritage;
        private final String name;
        private final String label;
        private final float density;
        private final float width;

        PlacePinDrawable(int color, String name, boolean heritage, float density) {
            fillColor = color;
            this.heritage = heritage;
            this.name = name;
            this.density = density;
            String shortName = name.split(" - ")[0];
            label = shortName.length() > 24 ? shortName.substring(0, 23).trim() + "…" : shortName;
            paint.setTextSize(12f);
            paint.setFakeBoldText(true);
            width = Math.max(CIRCLE, paint.measureText(label) + 18f);
        }

        float anchorY() { return (CIRCLE / 2f) / HEIGHT; }

        @Override
        public void draw(@NonNull Canvas canvas) {
            android.graphics.Rect bounds = getBounds();
            canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.scale(density, density);
            float center = width / 2f;

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xF5FFFFFF);
            canvas.drawRoundRect(0, 43, width, HEIGHT, 10, 10, paint);
            paint.setColor(0xFF2B2620);
            paint.setTextSize(12f);
            paint.setFakeBoldText(true);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(label, center, 58, paint);

            canvas.translate(center - CIRCLE / 2f, 0);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(20, 20, 20, paint);
            paint.setColor(fillColor);
            canvas.drawCircle(20, 20, 18, paint);
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            if (!heritage) {
                // calendar (event)
                canvas.drawRoundRect(12, 13, 28, 28, 2, 2, paint);
                canvas.drawLine(12, 18, 28, 18, paint);
                canvas.drawLine(16, 10, 16, 15, paint);
                canvas.drawLine(24, 10, 24, 15, paint);
            } else if (name.startsWith("Hồ ")) {
                // water
                for (int y = 15; y <= 25; y += 5) {
                    Path wave = new Path();
                    wave.moveTo(11, y);
                    wave.quadTo(15.5f, y - 4, 20, y);
                    wave.quadTo(24.5f, y + 4, 29, y);
                    canvas.drawPath(wave, paint);
                }
            } else if (name.startsWith("Hoàng thành") || name.startsWith("Thành ")) {
                // citadel
                Path wall = new Path();
                wall.moveTo(12, 29);
                wall.lineTo(12, 11);
                wall.lineTo(16, 11);
                wall.lineTo(16, 15);
                wall.lineTo(18, 15);
                wall.lineTo(18, 11);
                wall.lineTo(22, 11);
                wall.lineTo(22, 15);
                wall.lineTo(24, 15);
                wall.lineTo(24, 11);
                wall.lineTo(28, 11);
                wall.lineTo(28, 29);
                wall.close();
                canvas.drawPath(wall, paint);
            } else {
                // temple / monument
                Path roof = new Path();
                roof.moveTo(10, 16);
                roof.lineTo(20, 10);
                roof.lineTo(30, 16);
                roof.close();
                canvas.drawPath(roof, paint);
                for (int x = 13; x <= 27; x += 7) canvas.drawLine(x, 19, x, 26, paint);
                canvas.drawLine(10, 29, 30, 29, paint);
            }
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) { paint.setAlpha(alpha); }

        @Override
        public void setColorFilter(@Nullable android.graphics.ColorFilter colorFilter) { paint.setColorFilter(colorFilter); }

        @Override
        public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }

        @Override
        public int getIntrinsicWidth() { return Math.round(width * density); }

        @Override
        public int getIntrinsicHeight() { return Math.round(HEIGHT * density); }
    }
}
