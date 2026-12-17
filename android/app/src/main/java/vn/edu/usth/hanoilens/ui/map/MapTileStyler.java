package vn.edu.usth.hanoilens.ui.map;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.TilesOverlay;

/** Applies the Hanoi Lens paper-and-lake palette to raster tiles without recoloring pins or labels. */
public final class MapTileStyler {

    private MapTileStyler() {
    }

    public static void apply(@NonNull MapView mapView) {
        TilesOverlay tiles = mapView.getOverlayManager().getTilesOverlay();
        int placeholder = ContextCompat.getColor(
                mapView.getContext(), vn.edu.usth.hanoilens.R.color.surface_container_highest);
        tiles.setLoadingBackgroundColor(placeholder);
        tiles.setLoadingLineColor(placeholder);
        // Do not tint the raster tiles: preserve OSM's full-color roads, parks, and water.
    }
}
