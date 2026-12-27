package vn.edu.usth.hanoilens.modules.recap.service;

import java.util.Collection;
import org.springframework.stereotype.Component;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.DestinationRef;
import vn.edu.usth.hanoilens.shared.LocationPrecision;

/**
 * Location privacy ranking and display formatting for {@code JOURNEY} and {@code DESTINATION}
 * albums (SECURITY.md §6, Task T49). Never emits geographic coordinates or EXIF GPS.
 */
@Component
public class AlbumLocationFormatter {

    public int rank(String precisionName) {
        if (precisionName == null || precisionName.isBlank()) {
            return 0;
        }
        try {
            return rank(LocationPrecision.valueOf(precisionName));
        } catch (IllegalArgumentException ex) {
            return 0;
        }
    }

    public int rank(LocationPrecision precision) {
        if (precision == null) {
            return 0;
        }
        return switch (precision) {
            case NONE -> 0;
            case DISTRICT -> 1;
            case DESTINATION -> 2;
            case APPROXIMATE -> 3;
            case EXACT -> 4;
        };
    }

    public boolean exceedsPhotoPrecision(String albumPrecision, String photoPrecision) {
        return rank(albumPrecision) > rank(photoPrecision);
    }

    /**
     * Derives the strictest album-safe precision ({@code NONE}, {@code DISTRICT}, or
     * {@code DESTINATION}) permitted across a collection of photo precision strings.
     */
    public String strictestAlbumPrecision(Collection<String> photoPrecisions) {
        if (photoPrecisions == null || photoPrecisions.isEmpty()) {
            return LocationPrecision.DESTINATION.name();
        }
        int minRank = rank(LocationPrecision.DESTINATION);
        for (String p : photoPrecisions) {
            minRank = Math.min(minRank, rank(p));
        }
        return switch (minRank) {
            case 0 -> LocationPrecision.NONE.name();
            case 1 -> LocationPrecision.DISTRICT.name();
            default -> LocationPrecision.DESTINATION.name();
        };
    }

    /**
     * Formats the privacy-safe section/destination label for an album:
     * <ul>
     *   <li>{@code NONE}: empty string (no destination, district, or city name).</li>
     *   <li>{@code DISTRICT}: district only (never specific destination name or coordinates).</li>
     *   <li>{@code DESTINATION}: destination name (never coordinates).</li>
     * </ul>
     */
    public String formatDestinationLabel(String albumPrecision, DestinationRef destination) {
        if (LocationPrecision.NONE.name().equals(albumPrecision) || destination == null) {
            return "";
        }
        String district = destination.district() != null ? destination.district().trim() : "";
        String name = destination.name() != null ? destination.name().trim() : "";
        if (LocationPrecision.DISTRICT.name().equals(albumPrecision)) {
            return district.isEmpty() ? "" : district + ", Hà Nội";
        }
        return name;
    }

    /**
     * Formats a slightly richer header line for ZIP/PDF export summaries while still strictly
     * respecting {@code albumPrecision} (empty for {@code NONE}, district only for {@code DISTRICT},
     * destination + district for {@code DESTINATION}, never coordinates).
     */
    public String formatExportLocationLine(String albumPrecision, DestinationRef destination) {
        if (LocationPrecision.NONE.name().equals(albumPrecision) || destination == null) {
            return "";
        }
        String district = destination.district() != null ? destination.district().trim() : "";
        String name = destination.name() != null ? destination.name().trim() : "";
        if (LocationPrecision.DISTRICT.name().equals(albumPrecision)) {
            return district.isEmpty() ? "" : district + ", Hà Nội";
        }
        if (name.isEmpty()) {
            return district.isEmpty() ? "" : district + ", Hà Nội";
        }
        if (!district.isEmpty() && !name.contains(district)) {
            return name + ", " + district;
        }
        return name;
    }
}
