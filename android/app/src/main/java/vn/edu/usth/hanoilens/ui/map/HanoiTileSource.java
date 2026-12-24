package vn.edu.usth.hanoilens.ui.map;

import android.content.Context;
import java.io.File;
import org.osmdroid.config.Configuration;
import org.osmdroid.config.IConfigurationProvider;
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase;
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy;
import org.osmdroid.tileprovider.tilesource.XYTileSource;

/**
 * OSM standard tiles with an identifying User-Agent. osmdroid's built-in MAPNIK source sets
 * FLAG_USER_AGENT_NORMALIZED, which replaces the configured User-Agent with one derived from the package name.
 */
final class HanoiTileSource {

    static final OnlineTileSourceBase OSM = new XYTileSource("HanoiLensOSM", 0, 19, 256, ".png",
            new String[]{"https://tile.openstreetmap.org/"}, "\u00a9 OpenStreetMap contributors",
            new TileSourcePolicy(2, TileSourcePolicy.FLAG_NO_BULK
                    | TileSourcePolicy.FLAG_NO_PREVENTIVE
                    | TileSourcePolicy.FLAG_USER_AGENT_MEANINGFUL));

    private HanoiTileSource() {
    }

    /** Must run before a MapView is created or inflated. */
    static void configure(Context context) {
        IConfigurationProvider config = Configuration.getInstance();
        config.setUserAgentValue("HanoiLens/1.0 (+https://github.com/NMH1203/HanoiLens)");
        File cache = new File(context.getCacheDir(), "osmdroid");
        File tiles = new File(cache, "tiles");
        tiles.mkdirs();
        config.setOsmdroidBasePath(cache);
        config.setOsmdroidTileCache(tiles);
    }
}
