package vn.edu.usth.hanoilens.ui.map;

import android.content.Context;
import java.io.File;
import org.osmdroid.config.Configuration;
import org.osmdroid.config.IConfigurationProvider;
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase;
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy;
import org.osmdroid.tileprovider.tilesource.XYTileSource;

/**
 * OpenStreetMap Germany tile server (no API key required) with an identifying User-Agent.
 * Avoids ISP DNS resolution failures on tile.openstreetmap.org while preserving standard OSM tiles.
 */
final class HanoiTileSource {

    static final OnlineTileSourceBase OSM = new XYTileSource("HanoiLensOsmDe", 0, 19, 256, ".png",
            new String[]{"https://tile.openstreetmap.de/"}, "\u00a9 OpenStreetMap contributors",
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
