package com.theskyc.nreader;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

import com.theskyc.nreader.settings.ThemeSettings;

public final class OnboardingState {
    private static final String PREFERENCES = "Onboarding";
    private static final String KEY_ELIGIBLE = "eligible";
    private static final String KEY_COMPLETED = "completed";
    private static final String KEY_PAGE = "page";
    private static final String KEY_THEME = "theme";

    private OnboardingState() {
    }

    public static void initialize(Context context, boolean hadPreviousInstall) {
        SharedPreferences preferences = preferences(context);
        if (!preferences.contains(KEY_ELIGIBLE)) {
            preferences.edit()
                .putBoolean(KEY_ELIGIBLE, !hadPreviousInstall)
                .putBoolean(KEY_COMPLETED, hadPreviousInstall)
                .apply();
        }
    }

    static boolean shouldShow(Context context) {
        SharedPreferences preferences = preferences(context);
        return preferences.getBoolean(KEY_ELIGIBLE, false)
            && !preferences.getBoolean(KEY_COMPLETED, false);
    }

    static int page(Context context) {
        return Math.max(0, Math.min(2, preferences(context).getInt(KEY_PAGE, 0)));
    }

    static void setPage(Context context, int page) {
        preferences(context).edit().putInt(KEY_PAGE, Math.max(0, Math.min(2, page))).apply();
    }

    static String draftTheme(Context context) {
        return preferences(context).getString(KEY_THEME, ThemeSettings.SYSTEM);
    }

    static void setDraftTheme(Context context, String theme) {
        preferences(context).edit().putString(KEY_THEME, theme).apply();
    }

    @SuppressLint("ApplySharedPref")
    static void complete(Context context) {
        preferences(context).edit().putBoolean(KEY_COMPLETED, true).putInt(KEY_PAGE, 0).commit();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
