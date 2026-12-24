package com.theskyc.nreader;

import android.os.Looper;

import com.theskyc.nreader.async.database.ReaderPrefetchStatsStore;
import com.theskyc.nreader.components.views.GeneralPreferenceFragment;

import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class SettingsTestSupport {
    private SettingsTestSupport() {}

    /** Wait for settings database work before Robolectric tears down the test environment. */
    static void awaitDatabaseWork() throws Exception {
        ShadowLooper main = Shadows.shadowOf(Looper.getMainLooper());
        // Cache trims post to the main looper before submitting their disk work.
        main.idle();
        await(ReflectionHelpers.getStaticField(GeneralPreferenceFragment.class, "FAVORITE_PAGE_CACHE_WORKER"),
            "settings page cache");
        await(ReaderPrefetchStatsStore::executeIo, "reader prefetch statistics");
        // The activities have closed, so these callbacks only discard stale results.
        main.idle();
    }

    private static void await(Executor executor, String operation) throws Exception {
        FutureTask<Void> completed = new FutureTask<>(() -> null);
        executor.execute(completed);
        try {
            completed.get(10, TimeUnit.SECONDS);
        } catch (TimeoutException error) {
            throw new AssertionError("Timed out waiting for " + operation, error);
        }
    }
}
