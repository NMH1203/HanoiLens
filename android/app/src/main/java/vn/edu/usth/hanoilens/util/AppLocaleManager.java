package vn.edu.usth.hanoilens.util;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

/** Persists the in-app language choice and applies it to the whole app (restarts visible activities). */
public final class AppLocaleManager {

    public static final String KEY_LOCALE = "preferred_locale";
    public static final String VI = "vi-VN";
    public static final String EN = "en-US";

    private AppLocaleManager() {
    }

    /** Call from Application.onCreate so the saved language is active before any screen is shown. */
    public static void applySaved(@NonNull Context context) {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(toTag(getSaved(context))));
    }

    @NonNull
    public static String getSaved(@NonNull Context context) {
        return prefs(context).getString(KEY_LOCALE, VI);
    }

    public static void set(@NonNull Context context, @NonNull String locale) {
        String normalized = locale.toLowerCase().startsWith("en") ? EN : VI;
        prefs(context).edit().putString(KEY_LOCALE, normalized).apply();
        // Applies immediately; AppCompat recreates the running activities so every string is reloaded.
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(toTag(normalized)));
    }

    private static String toTag(String locale) {
        return locale.toLowerCase().startsWith("en") ? "en" : "vi";
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(ThemeModeManager.PREFS_NAME, Context.MODE_PRIVATE);
    }
}
