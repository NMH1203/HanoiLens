package vn.edu.usth.hanoilens.ui.map;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.util.AttributeSet;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polygon;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;
import java.util.ArrayList;
import java.util.List;
import java.io.File;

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

    public OsmMapView(@NonNull Context context) {
        this(context, null);
    }

    public OsmMapView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public OsmMapView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        File cache = new File(context.getCacheDir(), "osmdroid");
        File tileCache = new File(cache, "tiles");
        cache.mkdirs();
        tileCache.mkdirs();
        org.osmdroid.config.Configuration.getInstance().setUserAgentValue(context.getPackageName());
        org.osmdroid.config.Configuration.getInstance().setOsmdroidBasePath(cache);
        org.osmdroid.config.Configuration.getInstance().setOsmdroidTileCache(tileCache);
        mapView = new MapView(context);
        mapView.setTileSource(TileSourceFactory.MAPNIK);
        mapView.setMultiTouchControls(true);
        mapView.setTilesScaledToDpi(true);
        mapView.setMinZoomLevel(10.0);
        mapView.setMaxZoomLevel(19.0);
        mapView.getController().setZoom(13.0);
        mapView.getController().setCenter(new GeoPoint(21.0285, 105.8542));
        addView(mapView, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        myLocationOverlay = new MyLocationNewOverlay(new GpsMyLocationProvider(context), mapView);
        mapView.getOverlays().add(myLocationOverlay);

        TextView attribution = new TextView(context);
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

        applySystemTheme();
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
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
        marker.setIcon(new PlacePinDrawable(color, place.landmark, dp(40)));
        marker.setOnMarkerClickListener((clicked, map) -> {
            if (placeClickListener != null) placeClickListener.onPlaceClicked(place);
            return true;
        });
        mapView.getOverlays().add(marker);
        placeOverlays.add(marker);
        if (showLabel) mapView.post(marker::showInfoWindow);
        mapView.invalidate();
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

    private void applySystemTheme() {
        int nightMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (nightMode == Configuration.UI_MODE_NIGHT_YES) {
            // osmdroid uses OSM's light raster tiles; invert their luminance locally for a legible dark basemap.
            Paint darkMapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            float[] darkMatrix = {
                    -0.24f, -0.24f, -0.24f, 0, 195,
                    -0.24f, -0.24f, -0.24f, 0, 202,
                    -0.24f, -0.24f, -0.24f, 0, 214,
                    0, 0, 0, 1, 0
            };
            darkMapPaint.setColorFilter(new android.graphics.ColorMatrixColorFilter(darkMatrix));
            mapView.setLayerType(View.LAYER_TYPE_HARDWARE, darkMapPaint);
        } else {
            mapView.setLayerType(View.LAYER_TYPE_NONE, null);
        }
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** Compact marker matching the rounded, icon-led pins in the Figma map screens. */
    private static final class PlacePinDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int fillColor;
        private final boolean landmark;
        private final int size;

        PlacePinDrawable(int color, boolean landmark, int size) {
            fillColor = color;
            this.landmark = landmark;
            this.size = size;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            float scale = size / 40f;
            canvas.save();
            canvas.scale(scale, scale);
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(20, 20, 20, paint);
            paint.setColor(fillColor);
            canvas.drawCircle(20, 20, 18, paint);
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            if (landmark) {
                canvas.drawRoundRect(13, 14, 27, 27, 1.5f, 1.5f, paint);
                canvas.drawLine(11, 14, 29, 14, paint);
                canvas.drawLine(14, 12, 26, 12, paint);
                paint.setStrokeWidth(1.5f);
                canvas.drawLine(17, 17, 17, 24, paint);
                canvas.drawLine(23, 17, 23, 24, paint);
                canvas.drawLine(12, 28, 28, 28, paint);
            } else {
                Path roof = new Path();
                roof.moveTo(10, 17);
                roof.lineTo(20, 10);
                roof.lineTo(30, 17);
                canvas.drawPath(roof, paint);
                canvas.drawRect(13, 17, 27, 28, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRect(18, 21, 22, 28, paint);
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
        public int getIntrinsicWidth() { return size; }

        @Override
        public int getIntrinsicHeight() { return size; }
    }
}
