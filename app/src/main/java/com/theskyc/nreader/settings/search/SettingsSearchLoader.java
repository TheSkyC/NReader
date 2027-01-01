package com.theskyc.nreader.settings.search;

import android.content.Context;
import android.content.res.Configuration;

import androidx.annotation.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SettingsSearchLoader {
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    @Nullable private static Context application;
    @Nullable private static Configuration configuration;
    @Nullable private static CompletableFuture<Data> pending;

    public static final class Data {
        public final SettingsSearchIndex index;
        public final SettingsSearchHistory history;

        private Data(Context resources, Context application) {
            index = SettingsSearchIndex.load(resources);
            history = new SettingsSearchHistory(application);
        }
    }

    private SettingsSearchLoader() {}

    public static synchronized CompletableFuture<Data> prepare(Context context) {
        Configuration current = new Configuration(context.getResources().getConfiguration());
        Context applicationContext = context.getApplicationContext();
        if (pending != null && !pending.isCompletedExceptionally()
            && application == applicationContext && current.equals(configuration)) {
            return pending;
        }
        Context resources = applicationContext.createConfigurationContext(current);
        application = applicationContext;
        configuration = current;
        pending = CompletableFuture.supplyAsync(() -> new Data(resources, applicationContext), EXECUTOR);
        return pending;
    }
}
