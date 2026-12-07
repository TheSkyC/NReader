// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import android.content.Context;
import android.content.SharedPreferences;

public final class DownloadPreferences {
    public static final String SHOW_OPTIONS = "show_gallery_download_options";
    public static final String DEFAULT_METHOD = "default_gallery_download_method";
    public static final String PAGES = "pages";
    public static final String ZIP = "zip";

    private DownloadPreferences() { }

    public static boolean showOptions(Context context) {
        try {
            return preferences(context).getBoolean(SHOW_OPTIONS, true);
        } catch (ClassCastException exception) {
            return true;
        }
    }

    public static void setShowOptions(Context context, boolean show) {
        preferences(context).edit().putBoolean(SHOW_OPTIONS, show).apply();
    }

    public static String defaultMethod(Context context) {
        try {
            return ZIP.equals(preferences(context).getString(DEFAULT_METHOD, PAGES)) ? ZIP : PAGES;
        } catch (ClassCastException exception) {
            return PAGES;
        }
    }

    public static boolean prefersZip(Context context) {
        return ZIP.equals(defaultMethod(context));
    }

    public static void setDefaultMethod(Context context, String method) {
        preferences(context).edit().putString(DEFAULT_METHOD, ZIP.equals(method) ? ZIP : PAGES).apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("Settings", Context.MODE_PRIVATE);
    }
}
