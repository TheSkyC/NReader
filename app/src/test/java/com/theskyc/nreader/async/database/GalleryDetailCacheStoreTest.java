package com.theskyc.nreader.async.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.theskyc.nreader.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class GalleryDetailCacheStoreTest {
    private static final String SOURCE = "https://source.example/";
    private SQLiteDatabase database;
    private GalleryDetailCacheStore store;

    @Before public void setUp() {
        database = SQLiteDatabase.create(null);
        GalleryDetailCacheStore.createTable(database);
        store = new GalleryDetailCacheStore(database, 2, 1024 * 1024);
    }

    @After public void tearDown() {
        database.close();
    }

    private String detail(int id, String title) {
        return "{\"id\":" + id + ",\"media_id\":42,\"num_pages\":1,\"title\":{\"pretty\":\"" + title
            + "\"},\"cover\":{\"path\":\"galleries/42/cover.jpg\"},"
            + "\"thumbnail\":{\"path\":\"galleries/42/thumb.jpg\"},"
            + "\"pages\":[{\"path\":\"galleries/42/1.jpg\"}],\"tags\":[],\"is_favorited\":true}";
    }

    private void save(int id, long time) {
        GalleryDetailCacheStore.Request request = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", id);
        try {
            assertTrue(store.save(request, detail(id, "title"), time));
        } finally {
            GalleryDetailCacheStore.finishRequest(request);
        }
    }

    private GalleryDetailCacheStore.CachedDetail load(String source, String identity, int id, long time) {
        GalleryDetailCacheStore.Request request = GalleryDetailCacheStore.beginRequest(source, identity, id);
        try {
            return store.load(request, time);
        } finally {
            GalleryDetailCacheStore.finishRequest(request);
        }
    }

    @Test public void partitionsBySourceAndIdentityWithoutWritingThemOrFavoriteState() {
        save(1, 100);
        assertNotNull(load(SOURCE, "account-a", 1, 101));
        assertNull(load(SOURCE, "account-b", 1, 102));
        assertNull(load("https://other.example/", "account-a", 1, 103));
        assertNull(load(SOURCE, null, 1, 104));
        try (Cursor cursor = database.rawQuery("SELECT source_hash, identity_hash, payload FROM `"
            + GalleryDetailCacheStore.TABLE + "`", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals(64, cursor.getString(0).length());
            assertEquals(64, cursor.getString(1).length());
            assertFalse(cursor.getString(0).contains(SOURCE));
            assertFalse(cursor.getString(1).contains("account-a"));
            assertFalse(cursor.getString(2).contains("is_favorited"));
        }
    }

    @Test public void staleWritesAndInvalidResponsesDoNotReplaceGoodData() {
        GalleryDetailCacheStore.Request older = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 1);
        GalleryDetailCacheStore.Request newer = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 1);
        try {
            assertTrue(store.save(newer, detail(1, "new"), 200));
            assertFalse(store.save(older, detail(1, "old"), 100));
            assertFalse(store.save(newer, "{", 201));
            GalleryDetailCacheStore.CachedDetail result = store.load(newer, 202);
            assertNotNull(result);
            assertTrue(result.payload.contains("new"));
            assertEquals(200, result.syncedAt);
        } finally {
            GalleryDetailCacheStore.finishRequest(newer);
            assertFalse(GalleryDetailCacheStore.isCurrent(older));
            GalleryDetailCacheStore.finishRequest(older);
        }
    }

    @Test public void capacityEvictsLeastRecentlyAccessedDetail() {
        save(1, 100);
        save(2, 200);
        assertNotNull(load(SOURCE, "account-a", 1, 300));
        save(3, 400);
        assertNotNull(load(SOURCE, "account-a", 1, 401));
        assertNull(load(SOURCE, "account-a", 2, 402));
        assertNotNull(load(SOURCE, "account-a", 3, 403));
        assertEquals(1, store.cacheMetrics().entryEvictions);
    }

    @Test public void quotaReductionBatchesEntryEvictionMetricsAndSaturates() {
        store = new GalleryDetailCacheStore(database, 3, 1024 * 1024);
        save(1, 100);
        save(2, 200);
        save(3, 300);
        database.execSQL("UPDATE `" + GalleryDetailCacheStore.METRICS_TABLE + "` "
            + "SET entry_evictions=? WHERE id=1", new Object[]{Long.MAX_VALUE - 1});

        store = new GalleryDetailCacheStore(database, 1, 1024 * 1024);
        store.trimToLimits();

        assertEquals(1, store.stats().entries);
        assertEquals(Long.MAX_VALUE, store.cacheMetrics().entryEvictions);
    }

    @Test public void quotaReductionDeletesOldestEntriesAsOneOrderedBatch() {
        store = new GalleryDetailCacheStore(database, 10, 1024 * 1024);
        save(1, 100);
        save(2, 200);
        save(3, 300);
        save(4, 400);
        assertNotNull(load(SOURCE, "account-a", 1, 500));

        store = new GalleryDetailCacheStore(database, 2, 1024 * 1024);
        store.trimToLimits();

        assertNotNull(load(SOURCE, "account-a", 1, 501));
        assertNull(load(SOURCE, "account-a", 2, 502));
        assertNull(load(SOURCE, "account-a", 3, 503));
        assertNotNull(load(SOURCE, "account-a", 4, 504));
        assertEquals(2, store.cacheMetrics().entryEvictions);
    }

    @Test public void recordsAggregateMetricsAndKeepsThemAfterUserClear() {
        GalleryDetailCacheStore.Request missing = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 10);
        try {
            assertNull(store.load(missing, 100));
            assertTrue(store.recordRefreshSuccess(missing));
            assertTrue(store.recordRefreshFailure(missing));
        } finally {
            GalleryDetailCacheStore.finishRequest(missing);
        }

        GalleryDetailCacheStore.Request write = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 11);
        try {
            assertTrue(store.save(write, detail(11, "cached"), 200));
        } finally {
            GalleryDetailCacheStore.finishRequest(write);
        }
        GalleryDetailCacheStore.Request hit = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 11);
        try {
            assertNotNull(store.load(hit, 300));
            assertTrue(store.recordCacheHit(hit));
        } finally {
            GalleryDetailCacheStore.finishRequest(hit);
        }

        GalleryDetailCacheStore.CacheMetrics beforeClear = store.cacheMetrics();
        assertEquals(1, beforeClear.cacheHits);
        assertEquals(1, beforeClear.cacheMisses);
        assertEquals(1, beforeClear.refreshSuccesses);
        assertEquals(1, beforeClear.refreshFailures);
        assertEquals(0, beforeClear.cachedFallbacks);

        GalleryDetailCacheStore.ClearToken token = GalleryDetailCacheStore.markClearPending();
        store.clearAll(token);
        GalleryDetailCacheStore.CacheMetrics afterClear = store.cacheMetrics();
        assertEquals(0, store.stats().entries);
        assertEquals(beforeClear.cacheHits, afterClear.cacheHits);
        assertEquals(beforeClear.cacheMisses, afterClear.cacheMisses);
        assertEquals(beforeClear.refreshSuccesses, afterClear.refreshSuccesses);
        assertEquals(beforeClear.refreshFailures, afterClear.refreshFailures);
        assertEquals(beforeClear.cachedFallbacks, afterClear.cachedFallbacks);
        assertEquals(beforeClear.entryEvictions, afterClear.entryEvictions);
    }

    @Test public void clearAllReclaimsFreelistPagesInFileDatabase() throws Exception {
        File file = File.createTempFile("gallery-detail-cache", ".db");
        assertTrue(file.delete());
        SQLiteDatabase fileDatabase = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null,
            SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.CREATE_IF_NECESSARY);
        try {
            GalleryDetailCacheStore.initializeDatabase(fileDatabase);
            fileDatabase.beginTransaction();
            try {
                for (int i = 0; i < 18; i++) {
                    ContentValues values = new ContentValues();
                    values.put("source_hash", "a".repeat(64));
                    values.put("identity_hash", "b".repeat(64));
                    values.put("gallery_id", i + 1);
                    values.put("schema_version", GalleryDetailCachePayload.SCHEMA_VERSION);
                    values.put("synced_at", 1);
                    values.put("accessed_at", 1);
                    values.put("payload_bytes", 8192);
                    values.put("payload", "x".repeat(8192));
                    assertTrue(fileDatabase.insert(GalleryDetailCacheStore.TABLE, null, values) > 0);
                }
                fileDatabase.setTransactionSuccessful();
            } finally {
                fileDatabase.endTransaction();
            }
            fileDatabase.delete(GalleryDetailCacheStore.TABLE, null, null);
            assertTrue(pragmaInt(fileDatabase, "freelist_count") > 32);
            GalleryDetailCacheStore fileStore = new GalleryDetailCacheStore(fileDatabase, 250, 32L * 1024 * 1024);
            GalleryDetailCacheStore.ClearToken token = GalleryDetailCacheStore.markClearPending();
            fileStore.clearAll(token);
            assertEquals(0, pragmaInt(fileDatabase, "freelist_count"));
        } finally {
            fileDatabase.close();
            assertTrue(file.delete());
        }
    }

    private static int pragmaInt(SQLiteDatabase database, String name) {
        try (Cursor cursor = database.rawQuery("PRAGMA " + name, null)) {
            assertTrue(cursor.moveToFirst());
            return cursor.getInt(0);
        }
    }

    @Test public void staleLookupsDoNotCountAsMisses() {
        GalleryDetailCacheStore.Request stale = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 13);
        GalleryDetailCacheStore.Request current = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 13);
        try {
            assertNull(store.load(stale, 100));
            assertEquals(0, store.cacheMetrics().cacheMisses);
            assertNull(store.load(current, 101));
            assertEquals(1, store.cacheMetrics().cacheMisses);
        } finally {
            GalleryDetailCacheStore.finishRequest(stale);
            GalleryDetailCacheStore.finishRequest(current);
        }
    }

    @Test public void migratesVersionOneWithoutDroppingCachedDetails() {
        save(12, 100);
        database.execSQL("DROP TABLE `" + GalleryDetailCacheStore.METRICS_TABLE + "`");
        database.setVersion(1);

        GalleryDetailCacheStore.initializeDatabase(database);

        assertEquals(3, database.getVersion());
        try (Cursor cursor = database.rawQuery("SELECT COUNT(*) FROM `" + GalleryDetailCacheStore.TABLE + "`", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals(1, cursor.getInt(0));
        }
        GalleryDetailCacheStore.CacheMetrics metrics = store.cacheMetrics();
        assertEquals(0, metrics.cacheHits);
        assertEquals(0, metrics.cacheMisses);
        assertEquals(0, metrics.refreshSuccesses);
        assertEquals(0, metrics.refreshFailures);
        assertEquals(0, metrics.cachedFallbacks);
        assertEquals(0, metrics.entryEvictions);
    }

    @Test public void versionTwoUpgradePreservesDetailsAndMetrics() {
        save(14, 100);
        database.execSQL("UPDATE `" + GalleryDetailCacheStore.METRICS_TABLE
            + "` SET `cache_hits`=4, `refresh_failures`=2");
        database.execSQL("ALTER TABLE `" + GalleryDetailCacheStore.METRICS_TABLE + "` RENAME TO `MetricsBeforeFallbacks`");
        database.execSQL("CREATE TABLE `" + GalleryDetailCacheStore.METRICS_TABLE + "` ("
            + "`id` INTEGER PRIMARY KEY CHECK (`id`=1), `cache_hits` INTEGER NOT NULL DEFAULT 0,"
            + "`cache_misses` INTEGER NOT NULL DEFAULT 0, `refresh_successes` INTEGER NOT NULL DEFAULT 0,"
            + "`refresh_failures` INTEGER NOT NULL DEFAULT 0, `entry_evictions` INTEGER NOT NULL DEFAULT 0)");
        database.execSQL("INSERT INTO `" + GalleryDetailCacheStore.METRICS_TABLE
            + "` SELECT `id`, `cache_hits`, `cache_misses`, `refresh_successes`, `refresh_failures`, `entry_evictions`"
            + " FROM `MetricsBeforeFallbacks`");
        database.execSQL("DROP TABLE `MetricsBeforeFallbacks`");
        database.setVersion(2);

        GalleryDetailCacheStore.initializeDatabase(database);

        assertEquals(3, database.getVersion());
        assertNotNull(load(SOURCE, "account-a", 14, 200));
        assertEquals(4, store.cacheMetrics().cacheHits);
        assertEquals(2, store.cacheMetrics().refreshFailures);
        assertEquals(0, store.cacheMetrics().cachedFallbacks);
    }

    @Test public void byteBudgetEvictsOldEntriesAndRejectsAnOversizedReplacement() {
        int entryBytes = GalleryDetailCachePayload.create(detail(1, "title"), 1)
            .getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        store = new GalleryDetailCacheStore(database, 10, entryBytes + 8);
        save(1, 100);
        save(2, 200);
        assertNull(load(SOURCE, "account-a", 1, 201));
        GalleryDetailCacheStore.Request request = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 2);
        try {
            assertFalse(store.save(request, detail(2, "x".repeat(entryBytes)), 202));
            GalleryDetailCacheStore.CachedDetail cached = store.load(request, 203);
            assertNotNull(cached);
            assertTrue(cached.payload.contains("title"));
        } finally {
            GalleryDetailCacheStore.finishRequest(request);
        }
    }

    @Test public void accountClearPreservesOtherPartitionsAndRejectsLateWrites() {
        store = new GalleryDetailCacheStore(database, 10, 1024 * 1024);
        GalleryDetailCacheStore.Request old = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 1);
        GalleryDetailCacheStore.Request other = GalleryDetailCacheStore.beginRequest(SOURCE, "account-b", 1);
        GalleryDetailCacheStore.Request guest = GalleryDetailCacheStore.beginRequest(SOURCE, null, 1);
        try {
            assertTrue(store.save(old, detail(1, "first"), 100));
            assertTrue(store.save(other, detail(1, "second"), 100));
            assertTrue(store.save(guest, detail(1, "guest"), 100));
            store.clearAccount("account-a");
            assertFalse(store.save(old, detail(1, "late"), 200));
            assertFalse(GalleryDetailCacheStore.canDeliverCached(old));
            assertNotNull(store.load(other, 200));
            assertNotNull(store.load(guest, 200));
            assertNull(load(SOURCE, "account-a", 1, 200));
        } finally {
            GalleryDetailCacheStore.finishRequest(old);
            GalleryDetailCacheStore.finishRequest(other);
            GalleryDetailCacheStore.finishRequest(guest);
        }
    }

    @Test public void clearBlocksOldRequestsAndOverlappingClears() {
        save(1, 100);
        GalleryDetailCacheStore.Request old = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 1);
        GalleryDetailCacheStore.ClearToken first = GalleryDetailCacheStore.markClearPending();
        GalleryDetailCacheStore.ClearToken second = GalleryDetailCacheStore.markClearPending();
        try {
            assertNull(store.load(old, 101));
            assertFalse(store.save(old, detail(1, "stale"), 101));
            store.clearAll(first);
            GalleryDetailCacheStore.Request during = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 1);
            try {
                assertFalse(store.save(during, detail(1, "blocked"), 102));
            } finally {
                GalleryDetailCacheStore.finishRequest(during);
            }
            GalleryDetailCacheStore.cancelPendingClear(second);
            assertFalse(store.save(old, detail(1, "stale"), 103));
            assertNull(load(SOURCE, "account-a", 1, 104));
            save(1, 105);
            assertNotNull(load(SOURCE, "account-a", 1, 106));
        } finally {
            GalleryDetailCacheStore.cancelPendingClear(first);
            GalleryDetailCacheStore.cancelPendingClear(second);
            GalleryDetailCacheStore.finishRequest(old);
        }
    }

    @Test public void corruptPayloadIsDiscardedAndDoesNotBreakOtherEntries() {
        save(1, 100);
        save(2, 200);
        ContentValues corrupt = new ContentValues();
        corrupt.put("payload", "broken");
        database.update(GalleryDetailCacheStore.TABLE, corrupt, "gallery_id=1", null);
        assertNull(load(SOURCE, "account-a", 1, 300));
        assertEquals(1, store.cacheMetrics().cacheMisses);
        assertNotNull(load(SOURCE, "account-a", 2, 301));
        try (Cursor cursor = database.rawQuery("SELECT COUNT(*) FROM `" + GalleryDetailCacheStore.TABLE + "`", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals(1, cursor.getInt(0));
        }
    }

    @Test public void rejectsCorruptByteCountsAndOversizedStoredPayloads() {
        save(1, 100);
        save(2, 200);
        ContentValues corrupt = new ContentValues();
        int originalBytes;
        try (Cursor cursor = database.rawQuery("SELECT payload_bytes FROM `" + GalleryDetailCacheStore.TABLE
            + "` WHERE gallery_id=1", null)) {
            assertTrue(cursor.moveToFirst());
            originalBytes = cursor.getInt(0);
        }
        corrupt.put("payload_bytes", (1L << 32) + originalBytes);
        database.update(GalleryDetailCacheStore.TABLE, corrupt, "gallery_id=1", null);
        assertNull(load(SOURCE, "account-a", 1, 300));

        corrupt.clear();
        corrupt.put("payload", "x".repeat(GalleryDetailCachePayload.MAX_BYTES + 1));
        corrupt.put("payload_bytes", 1);
        database.update(GalleryDetailCacheStore.TABLE, corrupt, "gallery_id=2", null);
        assertNull(load(SOURCE, "account-a", 2, 301));

        save(1, 302);
        corrupt.clear();
        corrupt.put("schema_version", (1L << 32) + GalleryDetailCachePayload.SCHEMA_VERSION);
        database.update(GalleryDetailCacheStore.TABLE, corrupt, "gallery_id=1", null);
        assertNull(load(SOURCE, "account-a", 1, 303));
    }

    @Test public void failedClearReleasesThePendingClearToken() {
        SQLiteDatabase closedDatabase = SQLiteDatabase.create(null);
        GalleryDetailCacheStore closedStore = new GalleryDetailCacheStore(closedDatabase, 2, 1024);
        closedDatabase.close();
        GalleryDetailCacheStore.ClearToken clear = GalleryDetailCacheStore.markClearPending();
        try {
            closedStore.clearAll(clear);
            fail("Clearing a closed database should fail");
        } catch (IllegalStateException expected) {
            // The token must still be released by clearAll's failure path.
        }
        save(1, 100);
        assertNotNull(load(SOURCE, "account-a", 1, 101));
    }

    @Test public void queuedCacheDeliveryExpiresWhenClearStartsEvenAfterRequestFinishes() {
        GalleryDetailCacheStore.Request request = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 1);
        GalleryDetailCacheStore.finishRequest(request);
        assertTrue(GalleryDetailCacheStore.canDeliverCached(request));
        GalleryDetailCacheStore.ClearToken clear = GalleryDetailCacheStore.markClearPending();
        try {
            assertFalse(GalleryDetailCacheStore.canDeliverCached(request));
            store.clearAll(clear);
            assertFalse(GalleryDetailCacheStore.canDeliverCached(request));
        } finally {
            GalleryDetailCacheStore.cancelPendingClear(clear);
        }
    }

    @Test public void newerFinishedRequestInvalidatesOlderQueuedDeliveryForSameKey() {
        GalleryDetailCacheStore.Request older = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 1);
        GalleryDetailCacheStore.finishRequest(older);
        GalleryDetailCacheStore.Request other = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 2);
        GalleryDetailCacheStore.finishRequest(other);
        assertTrue(GalleryDetailCacheStore.canDeliverCached(older));
        GalleryDetailCacheStore.Request newer = GalleryDetailCacheStore.beginRequest(SOURCE, "account-a", 1);
        GalleryDetailCacheStore.finishRequest(newer);
        assertFalse(GalleryDetailCacheStore.canDeliverCached(older));
        assertTrue(GalleryDetailCacheStore.canDeliverCached(newer));
    }

    @Test public void changedLimitTrimsExistingDetailsAndOldStoreUsesNewLimit() {
        Context context = RuntimeEnvironment.getApplication();
        SharedPreferences preferences = context.getSharedPreferences("Settings", Context.MODE_PRIVATE);
        String key = context.getString(R.string.preference_key_gallery_detail_limit);
        preferences.edit().putString(key, "500").commit();
        store = new GalleryDetailCacheStore(database, context);
        try {
            for (int id = 1; id <= 251; id++) save(id, id);
            assertNotNull(load(SOURCE, "account-a", 1, 300));
            GalleryDetailCacheStore.Stats before = store.stats();
            assertEquals(251, before.entries);
            assertTrue(before.bytes > 0);
            assertEquals(300, before.lastAccessedAt);
            preferences.edit().putInt(key, 1000).commit();
            store.trimToLimits();
            assertEquals(250, store.stats().entries);
            assertNotNull(load(SOURCE, "account-a", 1, 301));
            assertNull(load(SOURCE, "account-a", 2, 302));
            save(252, 303);
            assertEquals(250, store.stats().entries);
            assertNull(load(SOURCE, "account-a", 3, 304));
        } finally {
            preferences.edit().remove(key).commit();
        }
    }

    @Test public void byteQuotaIsAppliedDuringMaintenance() {
        Context context = RuntimeEnvironment.getApplication();
        SharedPreferences preferences = context.getSharedPreferences("Settings", Context.MODE_PRIVATE);
        String entriesKey = context.getString(R.string.preference_key_gallery_detail_limit);
        String quotaKey = context.getString(R.string.preference_key_gallery_detail_quota);
        preferences.edit().putString(entriesKey, "1000").putString(quotaKey, "16").commit();
        store = new GalleryDetailCacheStore(database, context);
        try {
            save(1, 100);
            save(2, 200);
            ContentValues simulatedBytes = new ContentValues();
            simulatedBytes.put("payload_bytes", 10L * 1024 * 1024);
            database.update(GalleryDetailCacheStore.TABLE, simulatedBytes, null, null);
            store.trimToLimits();
            assertEquals(1, store.stats().entries);
            assertEquals(10L * 1024 * 1024, store.stats().bytes);
            try (Cursor cursor = database.rawQuery("SELECT gallery_id FROM `" + GalleryDetailCacheStore.TABLE + "`", null)) {
                assertTrue(cursor.moveToFirst());
                assertEquals(2, cursor.getInt(0));
            }
        } finally {
            preferences.edit().remove(entriesKey).remove(quotaKey).commit();
        }
    }
}
