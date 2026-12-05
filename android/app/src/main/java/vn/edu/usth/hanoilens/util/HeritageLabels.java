package vn.edu.usth.hanoilens.util;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import vn.edu.usth.hanoilens.R;

/** Maps backend enum values (docs/API.md §5) to Vietnamese labels. Unknown values give {@code null}. */
public final class HeritageLabels {

    private HeritageLabels() {
    }

    @Nullable
    public static String area(@NonNull Context context, @Nullable String area) {
        if (area == null) return null;
        switch (area) {
            case "CENTRAL":
                return context.getString(R.string.heritage_area_central);
            case "WEST":
                return context.getString(R.string.heritage_area_west);
            case "NORTH":
                return context.getString(R.string.heritage_area_north);
            case "OUTSKIRTS":
                return context.getString(R.string.heritage_area_outskirts);
            default:
                return null;
        }
    }

    @Nullable
    public static String bestTime(@NonNull Context context, @Nullable String bestTime) {
        if (bestTime == null) return null;
        switch (bestTime) {
            case "EARLY_MORNING":
                return context.getString(R.string.heritage_best_time_early_morning);
            case "MORNING":
                return context.getString(R.string.heritage_best_time_morning);
            case "AFTERNOON":
                return context.getString(R.string.heritage_best_time_afternoon);
            case "EVENING":
                return context.getString(R.string.heritage_best_time_evening);
            default:
                return null;
        }
    }

    /** "Đống Đa · Trung tâm", or whichever half is known. */
    @NonNull
    public static String districtAndArea(@NonNull Context context, @Nullable String district, @Nullable String area) {
        String areaLabel = area(context, area);
        boolean hasDistrict = district != null && !district.trim().isEmpty();
        if (hasDistrict && areaLabel != null) {
            return context.getString(R.string.heritage_meta_format, district, areaLabel);
        }
        if (hasDistrict) return district;
        return areaLabel == null ? "" : areaLabel;
    }
}
