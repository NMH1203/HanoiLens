package vn.edu.usth.hanoilens.modules.media.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Locale;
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

    /**
     * Formats privacy-safe location text for a watermarked photo export (Task T40, SECURITY.md §6):
     * <ul>
     *   <li>{@code NONE}: always empty string (no place name, district, or coordinates).</li>
     *   <li>{@code DISTRICT}: district name only (never specific destination name or coordinates).</li>
     *   <li>{@code DESTINATION}: destination and/or district name as requested (never coordinates).</li>
     *   <li>{@code APPROXIMATE}: requested place text + coarse 2-decimal public coordinates (~1.1 km).</li>
     *   <li>{@code EXACT}: requested place text + exact public landmark/destination coordinates (never EXIF GPS).</li>
     * </ul>
     */
    public String formatLocationDisplay(
            LocationPrecision precision,
            Collection<String> fields,
            PlaceRef destination,
            GeoPosition landmarkPosition) {
        if (precision == null || precision == LocationPrecision.NONE || fields == null || fields.isEmpty()) {
            return "";
        }
        boolean wantDestination = fields.contains("DESTINATION");
        boolean wantDistrict = fields.contains("DISTRICT");
        if (!wantDestination && !wantDistrict) {
            return "";
        }

        String destName = destination != null && destination.name() != null ? destination.name().trim() : "";
        String district = destination != null && destination.district() != null ? destination.district().trim() : "";

        StringBuilder sb = new StringBuilder();
        switch (precision) {
            case DISTRICT -> {
                if (!district.isEmpty()) {
                    sb.append(district).append(", Hà Nội");
                }
            }
            case DESTINATION, APPROXIMATE, EXACT -> {
                if (wantDestination && !destName.isEmpty()) {
                    sb.append(destName);
                    if (wantDistrict && !district.isEmpty() && !destName.contains(district)) {
                        sb.append(", ").append(district);
                    }
                } else if (wantDistrict && !district.isEmpty()) {
                    sb.append(district).append(", Hà Nội");
                }
            }
            case NONE -> {
                return "";
            }
        }

        if (precision == LocationPrecision.APPROXIMATE || precision == LocationPrecision.EXACT) {
            GeoPointDto coords = projectLocation(precision, destination, landmarkPosition);
            if (coords != null) {
                String fmt = precision == LocationPrecision.APPROXIMATE
                        ? "%.2f°N, %.2f°E"
                        : "%.4f°N, %.4f°E";
                String formattedCoords = String.format(Locale.ROOT, fmt, coords.latitude(), coords.longitude());
                if (!sb.isEmpty()) {
                    sb.append(" · ");
                }
                sb.append(formattedCoords);
            }
        }
        return sb.toString();
    }
}
