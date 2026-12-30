package com.theskyc.nreader.settings.search;

import android.content.Context;
import android.content.res.Configuration;

import androidx.annotation.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SettingsSearchLoader {
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    @Nullable private static Configuration configuration;
    @Nullable private static CompletableFuture<Data> pending;

    public static final class Data {
        public final SettingsSearchIndex index;
        public final SettingsSearchHistory history;

        private Data(Context context) {
            index = SettingsSearchIndex.load(context);
            history = new SettingsSearchHistory(context);
        }
    }

    private SettingsSearchLoader() {}

    public static synchronized CompletableFuture<Data> prepare(Context context) {
        Configuration current = new Configuration(context.getResources().getConfiguration());
        if (pending != null && !pending.isCompletedExceptionally() && current.equals(configuration)) {
            return pending;
        }
        Context resources = context.getApplicationContext().createConfigurationContext(current);
        configuration = current;
        pending = CompletableFuture.supplyAsync(() -> new Data(resources), EXECUTOR);
        return pending;
    }
}
