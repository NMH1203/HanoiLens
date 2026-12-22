package vn.edu.usth.hanoilens.ui.map;

import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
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
        // Soften and warm the tiles toward the paper look in Figma P09. Pins are separate overlays.
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(0.7f);
        matrix.postConcat(new ColorMatrix(new float[]{
                1f, 0, 0, 0, 6,
                0, 0.98f, 0, 0, 5,
                0, 0, 0.93f, 0, 4,
                0, 0, 0, 1, 0}));
        tiles.setColorFilter(new ColorMatrixColorFilter(matrix));
    }
}
