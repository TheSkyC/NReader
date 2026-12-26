package com.theskyc.nreader.async.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ContentValues;
import android.content.Context;

import com.theskyc.nreader.api.components.Ranges;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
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

    @Test
    public void repeatedSearchReplacesLegacyRecordAndKeepsTheNewSelectionOrder() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DatabaseHelper.DATABASE_NAME);
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            Tag tag = new Tag("sample tag", 1, 42, TagType.TAG, TagStatus.ACCEPTED);
            Tag character = new Tag("sample character", 1, 43, TagType.CHARACTER, TagStatus.AVOIDED);
            SearchHistoryEntry first = new SearchHistoryEntry(0, "fixture", new ArrayList<>(Arrays.asList(tag, character)),
                new Ranges(), "", true, false, new int[0], new int[0], 100);
            SearchHistoryEntry legacyEntry = new SearchHistoryEntry(0, "fixture",
                new ArrayList<>(Arrays.asList(character, tag)), new Ranges(), "", true, false,
                new int[0], new int[0], 100);
            ContentValues legacy = new ContentValues();
            legacy.put("spec", legacyEntry.toJson());
            legacy.put("query", first.getQuery());
            legacy.put("last_used", first.getLastUsed());
            helper.getWritableDatabase().insertOrThrow(SearchHistoryStore.TABLE_NAME, null, legacy);

            SearchHistoryStore.record(first);
            List<SearchHistoryEntry> afterFirst = load(context);
            assertEquals(1, afterFirst.size());
            assertEquals(TagType.TAG, afterFirst.get(0).getTags().get(0).getType());
            assertEquals(TagType.CHARACTER, afterFirst.get(0).getTags().get(1).getType());

            SearchHistoryStore.record(new SearchHistoryEntry(0, "fixture",
                new ArrayList<>(Arrays.asList(tag, character)), new Ranges(), "", true, true,
                new int[0], new int[0], 150));
            assertTrue(load(context).get(0).hasAppliedAccountRules());

            Tag updatedTag = new Tag("sample tag", 7, 42, TagType.TAG, TagStatus.ACCEPTED);
            SearchHistoryStore.record(new SearchHistoryEntry(0, "fixture",
                new ArrayList<>(Arrays.asList(character, updatedTag)), new Ranges(), "", false, false,
                new int[0], new int[0], 200));
            List<SearchHistoryEntry> afterRepeat = load(context);
            assertEquals(2, afterRepeat.size());
            assertFalse(afterRepeat.get(0).usesAccountRules());
            assertTrue(afterRepeat.get(1).hasAppliedAccountRules());
            assertEquals(TagType.CHARACTER, afterRepeat.get(0).getTags().get(0).getType());
            assertEquals(TagType.TAG, afterRepeat.get(0).getTags().get(1).getType());
            assertEquals(7, afterRepeat.get(0).getTags().get(1).getCount());
        }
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
