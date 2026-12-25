package com.theskyc.nreader.async.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;

import com.theskyc.nreader.components.classes.SearchHistoryEntry;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SearchHistoryStoreTest {
    @Test
    public void migratesLegacyKeywordsAndStoresCompleteSearches() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DatabaseHelper.DATABASE_NAME);
        DatabaseHelper helper = new DatabaseHelper(context);
        helper.getWritableDatabase();
        context.getSharedPreferences("SearchHistoryMigration", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("History", Context.MODE_PRIVATE).edit()
            .putStringSet("history", new java.util.HashSet<>(Arrays.asList("200|older query", "300|latest query")))
            .commit();

        List<SearchHistoryEntry> migrated = load(context);
        assertEquals(2, migrated.size());
        assertEquals("latest query", migrated.get(0).getQuery());

        SearchHistoryEntry advanced = new SearchHistoryEntry(0, "fixture", new ArrayList<>(),
            new com.theskyc.nreader.api.components.Ranges(), "popular-week", false, false,
            new int[0], new int[0], 400);
        SearchHistoryStore.record(advanced);
        List<SearchHistoryEntry> stored = load(context);
        assertEquals(3, stored.size());
        assertEquals("fixture", stored.get(0).getQuery());
        assertEquals("popular-week", stored.get(0).getSort());
        assertTrue(stored.get(0).getId() > 0);

        SearchHistoryStore.delete(stored.get(0).getId());
        List<SearchHistoryEntry> afterDelete = load(context);
        assertEquals(2, afterDelete.size());
        assertFalse(afterDelete.stream().anyMatch(entry -> entry.getQuery().equals("fixture")));
    }

    private static List<SearchHistoryEntry> load(Context context) throws InterruptedException {
        CountDownLatch loaded = new CountDownLatch(1);
        AtomicReference<List<SearchHistoryEntry>> result = new AtomicReference<>(Collections.emptyList());
        SearchHistoryStore.load(context, entries -> {
            result.set(entries);
            loaded.countDown();
        });
        assertTrue("search history load timed out", loaded.await(5, TimeUnit.SECONDS));
        return result.get();
    }
}
