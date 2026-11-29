// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.cache;

import android.app.Application;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class CacheClearHistoryTest {
    private Application context;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("cache_clear_history", 0).edit().clear().commit();
    }

    @Test public void managedClearRecordsOnlySuccessfulCategories() {
        ManagedCacheStorage.ClearResult result = new ManagedCacheStorage.ClearResult(
            0L, new IllegalStateException("image cache unavailable"), true, false, true, false, true);

        CacheClearHistory.recordManagedClear(context, result, 1234L);

        assertEquals(0L, CacheClearHistory.lastClearedAt(context, CacheClearHistory.Category.IMAGE));
        assertEquals(1234L, CacheClearHistory.lastClearedAt(context, CacheClearHistory.Category.FAVORITE_PAGES));
        assertEquals(0L, CacheClearHistory.lastClearedAt(context, CacheClearHistory.Category.BROWSE_PAGES));
        assertEquals(1234L, CacheClearHistory.lastClearedAt(context, CacheClearHistory.Category.GALLERY_DETAILS));
        assertEquals(0L, CacheClearHistory.lastClearedAt(context, CacheClearHistory.Category.READER_SNAPSHOTS));
        assertEquals(0L, CacheClearHistory.lastManagedClearAt(context));
    }

    @Test public void fullySuccessfulManagedClearRecordsAllCategoriesAndOverallTime() {
        ManagedCacheStorage.ClearResult result = new ManagedCacheStorage.ClearResult(
            0L, null, true, true, true, true, false);

        CacheClearHistory.recordManagedClear(context, result, 5678L);

        for (CacheClearHistory.Category category : CacheClearHistory.Category.values()) {
            assertEquals(category.name(), 5678L, CacheClearHistory.lastClearedAt(context, category));
        }
        assertEquals(5678L, CacheClearHistory.lastManagedClearAt(context));
    }

    @Test public void skippedReaderSnapshotsDoNotRecordFullManagedClear() {
        ManagedCacheStorage.ClearResult result = new ManagedCacheStorage.ClearResult(
            0L, null, true, true, true, false, true);

        CacheClearHistory.recordManagedClear(context, result, 9012L);

        assertEquals(9012L, CacheClearHistory.lastClearedAt(context, CacheClearHistory.Category.IMAGE));
        assertEquals(9012L, CacheClearHistory.lastClearedAt(context, CacheClearHistory.Category.GALLERY_DETAILS));
        assertEquals(0L, CacheClearHistory.lastClearedAt(context, CacheClearHistory.Category.READER_SNAPSHOTS));
        assertEquals(0L, CacheClearHistory.lastManagedClearAt(context));
    }
}
