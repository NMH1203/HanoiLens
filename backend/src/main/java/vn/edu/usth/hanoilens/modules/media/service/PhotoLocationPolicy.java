package vn.edu.usth.hanoilens.modules.media.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Component;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.GeoPosition;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.PlaceRef;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.GeoPointDto;
import vn.edu.usth.hanoilens.shared.LocationPrecision;

/**
 * Server-side location privacy policy for photos (SECURITY.md §6, Task T47).
 *
 * <p>Enforces monotonic privacy rank ({@code NONE < DISTRICT < DESTINATION < APPROXIMATE < EXACT})
 * to block precision escalation, and derives privacy-safe {@link GeoPointDto} projections strictly
 * from public destination/landmark coordinates — never from original EXIF GPS.
 */
@Component
public class PhotoLocationPolicy {

    private static final int APPROXIMATE_DECIMAL_SCALE = 2; // ~1.1 km grid

    public int rank(LocationPrecision precision) {
        return switch (precision) {
            case NONE -> 0;
            case DISTRICT -> 1;
            case DESTINATION -> 2;
            case APPROXIMATE -> 3;
            case EXACT -> 4;
        };
    }

    public boolean isMorePreciseThan(LocationPrecision requested, LocationPrecision allowed) {
        if (requested == null || allowed == null) {
            return false;
        }
        return rank(requested) > rank(allowed);
    }

    /**
     * Resolves the privacy-safe coordinate projection for a photo response:
     * <ul>
     *   <li>{@code NONE}, {@code DISTRICT}, {@code DESTINATION}: returns {@code null} (no coordinates).</li>
     *   <li>{@code APPROXIMATE}: returns destination public center rounded to 2 decimal places (~1.1 km).</li>
     *   <li>{@code EXACT}: returns landmark public coordinates if present, otherwise destination public center.</li>
     * </ul>
     */
    public GeoPointDto projectLocation(LocationPrecision precision, PlaceRef destination, GeoPosition landmarkPosition) {
        if (precision == null) {
            return null;
        }
        return switch (precision) {
            case NONE, DISTRICT, DESTINATION -> null;
            case APPROXIMATE -> {
                if (destination == null || destination.latitude() == null || destination.longitude() == null) {
                    yield null;
                }
                yield new GeoPointDto(roundCoarse(destination.latitude()), roundCoarse(destination.longitude()));
            }
            case EXACT -> {
                if (landmarkPosition != null) {
                    yield new GeoPointDto(landmarkPosition.latitude(), landmarkPosition.longitude());
                }
                if (destination != null && destination.latitude() != null && destination.longitude() != null) {
                    yield new GeoPointDto(destination.latitude(), destination.longitude());
                }
                yield null;
            }
        };
    }

    private static double roundCoarse(double value) {
        return BigDecimal.valueOf(value).setScale(APPROXIMATE_DECIMAL_SCALE, RoundingMode.HALF_UP).doubleValue();
    }
}
