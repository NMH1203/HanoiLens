package vn.edu.usth.hanoilens.util;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import androidx.annotation.NonNull;
import java.util.Locale;

/**
 * "Chỉ đường" (UI_DESIGN P10, ADR 013): hands the public coordinates of the destination to an installed map app.
 * The app draws no route itself, and the user's own position never leaves the map app.
 */
public final class MapIntents {

    private MapIntents() {
    }

    /** @return true when some app accepted the intent. */
    public static boolean openDirections(@NonNull Context context, double latitude, double longitude,
                                         @NonNull String label) {
        String coordinates = String.format(Locale.US, "%.6f,%.6f", latitude, longitude);

        // 1) Google Maps (or any browser) straight to directions to the destination.
        Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse(
                "https://www.google.com/maps/dir/?api=1&destination=" + coordinates));
        if (start(context, web)) return true;

        // 2) Any app that handles geo: URIs.
        Intent geo = new Intent(Intent.ACTION_VIEW, Uri.parse(
                "geo:" + coordinates + "?q=" + coordinates + "(" + Uri.encode(label) + ")"));
        return start(context, geo);
    }

    private static boolean start(Context context, Intent intent) {
        try {
            context.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException exception) {
            return false;
        }
    }
}
