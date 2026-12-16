package vn.edu.usth.hanoilens.util;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;

/**
 * Manages persisted DayNight theme mode across the application (UI_DESIGN §2.4 / T55).
 */
public final class ThemeModeManager {

    public static final String PREFS_NAME = "hanoilens_ui_prefs";
    public static final String KEY_THEME_MODE = "theme_mode";

    public static final String MODE_SYSTEM = "SYSTEM";
    public static final String MODE_LIGHT = "LIGHT";
    public static final String MODE_DARK = "DARK";

    private ThemeModeManager() {
    }

    public static void applySavedTheme(@NonNull Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String saved = prefs.getString(KEY_THEME_MODE, MODE_SYSTEM);
        AppCompatDelegate.setDefaultNightMode(toNightModeInt(saved));
    }

    public static void setThemeMode(@NonNull Context context, @NonNull String mode) {
        String normalized = normalizeMode(mode);
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_THEME_MODE, normalized).apply();
        AppCompatDelegate.setDefaultNightMode(toNightModeInt(normalized));
    }

    @NonNull
    public static String getSavedThemeMode(@NonNull Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return normalizeMode(prefs.getString(KEY_THEME_MODE, MODE_SYSTEM));
    }

    public static int toNightModeInt(String mode) {
        if (MODE_LIGHT.equalsIgnoreCase(mode)) {
            return AppCompatDelegate.MODE_NIGHT_NO;
        }
        if (MODE_DARK.equalsIgnoreCase(mode)) {
            return AppCompatDelegate.MODE_NIGHT_YES;
        }
        return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
    }

    @NonNull
    public static String normalizeMode(String mode) {
        if (MODE_LIGHT.equalsIgnoreCase(mode)) {
            return MODE_LIGHT;
        }
        if (MODE_DARK.equalsIgnoreCase(mode)) {
            return MODE_DARK;
        }
        return MODE_SYSTEM;
    }
}
