package com.theskyc.nreader.async.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ReaderPrefetchStatsStoreTest {
    private SQLiteDatabase database;
    private ReaderPrefetchStatsStore store;

    @Before public void setUp() {
        database = SQLiteDatabase.create(null);
        ReaderPrefetchStatsStore.createTable(database);
        store = new ReaderPrefetchStatsStore(database);
    }

    @After public void tearDown() {
        if (database != null) database.close();
    }

    @Test public void aggregatesResponseBytesAndActiveRequestCancellations() {
        store.recordSession(150, 2);
        store.recordSession(350, 4);

        ReaderPrefetchStatsStore.Stats stats = store.stats();
        assertEquals(500, stats.responseBodyBytes);
        assertEquals(6, stats.cancelledRequests);
        assertFalse(stats.isEmpty());
    }

    @Test public void zeroMetricsDoNotCreateActivity() {
        store.recordSession(0, 0);

        assertTrue(store.stats().isEmpty());
    }

    @Test public void rejectsNegativeMetrics() {
        try {
            store.recordSession(-1, 0);
            fail("Negative response bytes must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(store.stats().isEmpty());
        }
    }

    @Test public void saturatesCountersInsteadOfOverflowing() {
        database.execSQL("UPDATE ReaderPrefetchStats SET response_body_bytes=?, cancelled_requests=?",
            new Object[]{Long.MAX_VALUE - 4, Long.MAX_VALUE - 3});

        store.recordSession(10, 9);

        ReaderPrefetchStatsStore.Stats stats = store.stats();
        assertEquals(Long.MAX_VALUE, stats.responseBodyBytes);
        assertEquals(Long.MAX_VALUE, stats.cancelledRequests);
    }

    @Test public void aggregatesVisibleWaitIncludingReadyPages() {
        store.recordVisibleWait(0);
        store.recordVisibleWait(250);
        assertEquals(2, store.stats().visibleWaitSamples);
        assertEquals(250, store.stats().visibleWaitMillis);
        try {
            store.recordVisibleWait(-1);
            fail("Negative wait must be rejected");
        } catch (IllegalArgumentException expected) {
            assertEquals(2, store.stats().visibleWaitSamples);
        }
    }

    @Test public void aggregatesBatchedWaitTotalsWithoutOverflow() {
        store.recordVisibleWaitTotals(3, 120);
        store.recordVisibleWaitTotals(2, 80);
        assertEquals(5, store.stats().visibleWaitSamples);
        assertEquals(200, store.stats().visibleWaitMillis);
        store.recordVisibleWaitTotals(Long.MAX_VALUE, Long.MAX_VALUE);
        assertEquals(Long.MAX_VALUE, store.stats().visibleWaitSamples);
        assertEquals(Long.MAX_VALUE, store.stats().visibleWaitMillis);
        try {
            store.recordVisibleWaitTotals(0, 1);
            fail("Elapsed time requires at least one sample");
        } catch (IllegalArgumentException expected) {
            assertEquals(Long.MAX_VALUE, store.stats().visibleWaitMillis);
        }
    }

    @Test public void upgradePreservesPrefetchTotals() throws Exception {
        java.io.File directory = java.nio.file.Files.createTempDirectory("reader-stats-upgrade").toFile();
        java.io.File file = new java.io.File(directory, "reader-prefetch-stats.db");
        try (SQLiteDatabase old = SQLiteDatabase.openOrCreateDatabase(file, null)) {
            old.execSQL("CREATE TABLE ReaderPrefetchStats (id INTEGER PRIMARY KEY, response_body_bytes INTEGER NOT NULL, cancelled_requests INTEGER NOT NULL)");
            old.execSQL("INSERT INTO ReaderPrefetchStats VALUES (1, 42, 3)");
            old.setVersion(1);
        }
        Context application = RuntimeEnvironment.getApplication();
        Context isolated = new ContextWrapper(application) {
            @Override public Context getApplicationContext() { return this; }
            @Override public java.io.File getCacheDir() { return directory; }
        };
        try (ReaderPrefetchStatsStore upgraded = ReaderPrefetchStatsStore.open(isolated)) {
            assertEquals(42, upgraded.stats().responseBodyBytes);
            assertEquals(3, upgraded.stats().cancelledRequests);
            upgraded.recordVisibleWait(25);
            assertEquals(1, upgraded.stats().visibleWaitSamples);
            assertEquals(25, upgraded.stats().visibleWaitMillis);
        }
    }

    @Test public void unsupportedDatabaseVersionPreservesExistingStatistics() throws Exception {
        java.io.File directory = java.nio.file.Files.createTempDirectory("reader-stats-version").toFile();
        java.io.File file = new java.io.File(directory, "reader-prefetch-stats.db");
        try (SQLiteDatabase future = SQLiteDatabase.openOrCreateDatabase(file, null)) {
            ReaderPrefetchStatsStore.createTable(future);
            future.execSQL("UPDATE ReaderPrefetchStats SET response_body_bytes=42 WHERE id=1");
            future.setVersion(3);
        }
        Context application = RuntimeEnvironment.getApplication();
        Context isolated = new ContextWrapper(application) {
            @Override public Context getApplicationContext() { return this; }
            @Override public java.io.File getCacheDir() { return directory; }
        };

        try {
            ReaderPrefetchStatsStore.open(isolated).close();
            fail("An unsupported version must not be opened or reset");
        } catch (SQLiteException expected) {
            // Preserve the newer database for a compatible application version.
        }
        try (SQLiteDatabase unchanged = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null,
            SQLiteDatabase.OPEN_READONLY)) {
            assertEquals(3, unchanged.getVersion());
            try (android.database.Cursor cursor = unchanged.rawQuery(
                "SELECT response_body_bytes FROM ReaderPrefetchStats WHERE id=1", null)) {
                assertTrue(cursor.moveToFirst());
                assertEquals(42, cursor.getLong(0));
            }
        }
    }
}
