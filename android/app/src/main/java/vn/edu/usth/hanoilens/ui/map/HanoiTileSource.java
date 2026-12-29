package vn.edu.usth.hanoilens.ui.map;

import android.content.Context;
import java.io.File;
import org.osmdroid.config.Configuration;
import org.osmdroid.config.IConfigurationProvider;
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase;
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy;
import org.osmdroid.tileprovider.tilesource.XYTileSource;

/**
 * CartoDB Voyager (OSM-backed) tiles served over CDN with an identifying User-Agent.
 * Avoids DNS failures and strict rate limits on tile.openstreetmap.org on mobile networks in Vietnam.
 */
final class HanoiTileSource {

    static final OnlineTileSourceBase OSM = new XYTileSource("HanoiLensVoyager", 0, 19, 256, ".png",
            new String[]{
                    "https://a.basemaps.cartocdn.com/rastertiles/voyager/",
                    "https://b.basemaps.cartocdn.com/rastertiles/voyager/",
                    "https://c.basemaps.cartocdn.com/rastertiles/voyager/",
                    "https://d.basemaps.cartocdn.com/rastertiles/voyager/"
            }, "\u00a9 OpenStreetMap \u00b7 \u00a9 CARTO",
            new TileSourcePolicy(4, TileSourcePolicy.FLAG_NO_BULK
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
