// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.activities;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.work.Configuration;

import com.google.android.material.color.DynamicColors;
import com.theskyc.nreader.AccountLoginActivity;
import com.theskyc.nreader.ApiKeyActivity;
import com.theskyc.nreader.BuildConfig;
import com.theskyc.nreader.R;
import com.theskyc.nreader.SettingsActivity;
import com.theskyc.nreader.TagFilterActivity;
import com.theskyc.nreader.ZoomActivity;
import com.theskyc.nreader.components.reader.ReaderWindowInsets;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.downloader.DownloadGalleryV2;
import com.theskyc.nreader.async.UpdateCheckWorker;
import com.theskyc.nreader.async.LegacyWorkerFactory;
import com.theskyc.nreader.async.TagCatalogSeedWorker;
import com.theskyc.nreader.async.TagTranslationKeyRebuildWorker;
import com.theskyc.nreader.async.UpdateStateRecovery;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.TagV2;
import com.theskyc.nreader.settings.ThemeSettings;
import com.theskyc.nreader.utility.network.NetworkUtil;

public class CrashApplication extends Application implements Configuration.Provider {

    @NonNull
    @Override
    public Configuration getWorkManagerConfiguration() {
        return new Configuration.Builder().setWorkerFactory(new LegacyWorkerFactory()).build();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        AccountRuntime.initialize(this);
        AppCompatDelegate.setCompatVectorFromResourcesEnabled(true);
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        boolean hadPreviousInstall = preferences.contains("last_version")
            || getDatabasePath("Entries.db").exists();
        com.theskyc.nreader.OnboardingState.initialize(this, hadPreviousInstall);
        ThemeSettings.apply(this, ThemeSettings.selected(this));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            DynamicColors.applyToActivitiesIfAvailable(this,
                (activity, themeOverlay) -> shouldApplyDynamicColors(activity));
        }
        Global.initStorage(this);
        //noinspection resource
        Database.setDatabase(new DatabaseHelper(getApplicationContext()).getWritableDatabase());
        String version = Global.getLastVersion(this);
        if (!BuildConfig.VERSION_NAME.equals(version))
            afterUpdateChecks(preferences, version);

        Global.initFromShared(this);
        Login.startBlacklistSync();
        UpdateStateRecovery.reconcileStored(this);
        NetworkUtil.initConnectivity(this);
        TagV2.initMinCount(this);
        TagV2.initSortByName(this);
        TagV2.initStatusFilter(this);
        TagV2.initTranslatedOnly(this);
        TagCatalogSeedWorker.schedule(this);
        TagTranslationKeyRebuildWorker.schedule(this);
        DownloadGalleryV2.loadDownloads(this);
        UpdateCheckWorker.schedule(this);
        registerActivityLifecycleCallbacks(new CustomActivityLifecycleCallback());
    }

    static boolean shouldApplyDynamicColors(@NonNull Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            && !context.getSharedPreferences("Settings", 0)
                .getBoolean(context.getString(R.string.preference_key_black_theme), false);
    }

    private void afterUpdateChecks(SharedPreferences preferences, String oldVersion) {
        SharedPreferences.Editor editor = preferences.edit();
        if ("0.0.0".equals(oldVersion))
            editor.putBoolean(getString(R.string.preference_key_check_update), true);
        editor.apply();
        Global.setLastVersion(this);
    }


    static WindowInsetsCompat applyWindowInsets(Activity activity, View view, WindowInsetsCompat insets) {
        if (activity instanceof ZoomActivity) {
            ReaderWindowInsets.apply(view, insets);
            return WindowInsetsCompat.CONSUMED;
        }
        Insets barsInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars());
        int bottom = barsInsets.bottom;
        if (activity instanceof com.theskyc.nreader.GalleryActivity || activity instanceof TagFilterActivity
            || activity instanceof com.theskyc.nreader.SearchActivity
            || activity instanceof SettingsActivity || activity instanceof AccountLoginActivity
            || activity instanceof ApiKeyActivity) {
            bottom = Math.max(bottom, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
        }
        view.setPadding(barsInsets.left, barsInsets.top, barsInsets.right, bottom);
        return WindowInsetsCompat.CONSUMED;
    }

    private static class CustomActivityLifecycleCallback implements ActivityLifecycleCallbacks {
        private int startedActivities;

        @Override
        public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
            View rootView = activity.getWindow().getDecorView().getRootView();
            ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, insets) -> applyWindowInsets(activity, v, insets));
        }

        @Override
        public void onActivityDestroyed(@NonNull Activity activity) {

        }

        @Override
        public void onActivityPaused(@NonNull Activity activity) {

        }

        @Override
        public void onActivityResumed(@NonNull Activity activity) {

        }

        @Override
        public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {

        }

        @Override
        public void onActivityStarted(@NonNull Activity activity) {
            startedActivities++;
        }

        @Override
        public void onActivityStopped(@NonNull Activity activity) {
            startedActivities = Math.max(0, startedActivities - 1);
            if (startedActivities == 0) {
                com.theskyc.nreader.components.feedback.FeedbackCenter.onProcessBackground();
            }
        }
    }
}
