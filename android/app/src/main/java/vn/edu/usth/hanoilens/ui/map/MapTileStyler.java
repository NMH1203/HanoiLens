package vn.edu.usth.hanoilens.ui.map;

import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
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
        int paper = ContextCompat.getColor(mapView.getContext(), vn.edu.usth.hanoilens.R.color.map_paper);
        tiles.setLoadingBackgroundColor(paper);
        tiles.setLoadingLineColor(paper);
        // Soft, warm "paper" tone on the tiles only; pins and labels keep their own colours.
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(0.85f);
        matrix.postConcat(new ColorMatrix(new float[]{
                0.94f, 0, 0, 0, 18,
                0, 0.93f, 0, 0, 16,
                0, 0, 0.88f, 0, 16,
                0, 0, 0, 1, 0}));
        tiles.setColorFilter(new ColorMatrixColorFilter(matrix));
    }
}
