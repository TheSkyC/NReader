package com.theskyc.nreader.async.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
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
}
