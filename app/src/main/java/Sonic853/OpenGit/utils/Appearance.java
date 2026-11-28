package com.Sonic853.OpenGit.utils;

import android.content.Context;
import android.preference.PreferenceManager;
import androidx.annotation.StyleRes;
import androidx.appcompat.app.AppCompatDelegate;
import com.Sonic853.OpenGit.R;

public final class Appearance {
    public static final String NIGHT_MODE = "pref_night_mode";
    public static final String PALETTE = "pref_palette";

    private Appearance() {}

    public static void applyNightMode(Context context) {
        String mode = PreferenceManager.getDefaultSharedPreferences(context).getString(NIGHT_MODE, "light");
        AppCompatDelegate.setDefaultNightMode(switch (mode) {
            case "dark" -> AppCompatDelegate.MODE_NIGHT_YES;
            case "system" -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
            default -> AppCompatDelegate.MODE_NIGHT_NO;
        });
    }

    @StyleRes
    public static int theme(Context context) {
        String palette = PreferenceManager.getDefaultSharedPreferences(context).getString(PALETTE, "classic");
        return switch (palette) {
            case "ocean" -> R.style.AppTheme_Ocean;
            case "forest" -> R.style.AppTheme_Forest;
            default -> R.style.AppTheme;
        };
    }
}
