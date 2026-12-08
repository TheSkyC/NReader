package com.theskyc.nreader.settings;

import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;

import androidx.appcompat.app.AppCompatDelegate;

import com.theskyc.nreader.R;

public final class ThemeSettings {
    public static final String SYSTEM = "system";
    public static final String LIGHT = "light";
    public static final String DARK = "dark";
    public static final String BLACK = "black";

    private ThemeSettings() {
    }

    public static String selected(Context context) {
        return context.getSharedPreferences("Settings", Context.MODE_PRIVATE)
            .getString(context.getString(R.string.preference_key_theme_select), SYSTEM);
    }

    public static boolean isValid(String value) {
        return SYSTEM.equals(value) || LIGHT.equals(value) || DARK.equals(value) || BLACK.equals(value);
    }

    public static int appCompatNightMode(String value) {
        if (LIGHT.equals(value)) return AppCompatDelegate.MODE_NIGHT_NO;
        if (DARK.equals(value) || BLACK.equals(value)) return AppCompatDelegate.MODE_NIGHT_YES;
        return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
    }

    public static int applicationNightMode(String value) {
        if (LIGHT.equals(value)) return UiModeManager.MODE_NIGHT_NO;
        if (DARK.equals(value) || BLACK.equals(value)) return UiModeManager.MODE_NIGHT_YES;
        return UiModeManager.MODE_NIGHT_AUTO;
    }

    public static int previewNightMode(Context context, String value) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !SYSTEM.equals(value)
            || SYSTEM.equals(selected(context))) return appCompatNightMode(value);
        int systemMode = Resources.getSystem().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return systemMode == Configuration.UI_MODE_NIGHT_YES
            ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO;
    }

    public static void apply(Context context, String value) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(UiModeManager.class).setApplicationNightMode(applicationNightMode(value));
        } else {
            AppCompatDelegate.setDefaultNightMode(appCompatNightMode(value));
        }
    }
}
