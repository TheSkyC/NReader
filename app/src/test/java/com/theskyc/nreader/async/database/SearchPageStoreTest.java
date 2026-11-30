package com.theskyc.nreader.async.database;

import android.app.Application;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SearchPageStoreTest {
    private SQLiteDatabase database;
    private SearchPageStore store;

    @Before public void setUp() {
        database = SQLiteDatabase.create(null);
        SearchPageStore.createTable(database);
        store = new SearchPageStore(database);
    }

    @After public void tearDown() {
        database.close();
    }

    @Test public void unsupportedVersionPreservesCachedPages() throws Exception {
        String url = "https://example.test/search?page=2";
        SearchPageStore.Request request = store.beginRequest(null, url);
        assertTrue(store.save(request, response(101, "preserved"), 5, 100));
        store.finishRequest(request);
        database.setVersion(99);
        try {
            SearchPageStore.initializeDatabase(database);
            org.junit.Assert.fail("Unsupported cache versions must not be reset");
        } catch (IllegalStateException expected) {
            assertEquals(99, database.getVersion());
        }
        SearchPageStore.Request read = store.beginRequest(null, url);
        assertNotNull(store.load(read, 200));
        store.finishRequest(read);
    }

    @Test public void cacheIsScopedToIdentityAndCompleteRequestUrlWithoutPersistingEither() throws Exception {
        String identity = "account-fingerprint";
        String url = "https://nhentai.net/api/v2/search?query=private+query&page=2";
        SearchPageStore.Request write = store.beginRequest(identity, url);
        assertTrue(store.save(write, response(101, "cached"), 5, 100));

        try (Cursor cursor = database.query(SearchPageStore.TABLE_NAME,
            new String[]{"identity_hash", "request_hash", "payload"}, null, null, null, null, null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals(64, cursor.getString(0).length());
            assertEquals(64, cursor.getString(1).length());
            assertFalse(cursor.getString(0).contains(identity));
            assertFalse(cursor.getString(1).contains(url));
            assertFalse(cursor.getString(2).contains("private query"));
        }

        SearchPageStore.Request same = store.beginRequest(identity, url);
        assertNotNull(store.load(same, 200));
        store.finishRequest(same);

        SearchPageStore.Request otherIdentity = store.beginRequest("other-account", url);
        assertNull(store.load(otherIdentity, 300));
        store.finishRequest(otherIdentity);

        SearchPageStore.Request otherSearch = store.beginRequest(identity,
            "https://nhentai.net/api/v2/search?query=other&page=2");
        assertNull(store.load(otherSearch, 400));
        store.finishRequest(otherSearch);
        store.finishRequest(write);
    }

    @Test public void maintenanceReclaimsAllIncrementalVacuumPages() throws Exception {
        File file = File.createTempFile("search-cache-vacuum", ".db",
            org.robolectric.RuntimeEnvironment.getApplication().getCacheDir());
        SQLiteDatabase fileDatabase = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null,
            SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.CREATE_IF_NECESSARY);
        try {
            SearchPageStore.initializeDatabase(fileDatabase);
            assertEquals(2, pragmaInt(fileDatabase, "auto_vacuum"));
            SearchPageStore fileStore = new SearchPageStore(fileDatabase);
            fileDatabase.beginTransaction();
            try {
                for (int i = 0; i < 18; i++) {
                    ContentValues values = new ContentValues();
                    values.put("identity_hash", "a".repeat(64));
                    values.put("request_hash", String.format(java.util.Locale.ROOT, "%064x", i + 1));
                    values.put("schema_version", 1);
                    values.put("page_count", 1);
                    values.put("synced_at", 1);
                    values.put("accessed_at", 1);
                    values.put("payload_bytes", 8192);
                    values.put("payload", "x".repeat(8192));
                    values.put("write_token", 1);
                    values.put("collection_hash", "c".repeat(64));
                    values.put("page_number", 1);
                    assertTrue(fileDatabase.insert(SearchPageStore.TABLE_NAME, null, values) > 0);
                }
                fileDatabase.setTransactionSuccessful();
            } finally {
                fileDatabase.endTransaction();
            }
            fileDatabase.delete(SearchPageStore.TABLE_NAME, null, null);
            assertTrue(pragmaInt(fileDatabase, "freelist_count") > 32);

            fileStore.compactAfterMaintenance();

            assertEquals(0, pragmaInt(fileDatabase, "freelist_count"));
        } finally {
            fileDatabase.close();
            file.delete();
        }
    }

    private static int pragmaInt(SQLiteDatabase database, String name) {
        try (Cursor cursor = database.rawQuery("PRAGMA " + name, null)) {
            assertTrue(cursor.moveToFirst());
            return cursor.getInt(0);
        }
    }

    @Test public void compactWithoutFreePagesIsNoOp() {
        assertEquals(0, pragmaInt(database, "freelist_count"));
        store.compactAfterMaintenance();
        assertEquals(0, pragmaInt(database, "freelist_count"));
    }

    @Test public void metricIncrementSaturatesAtLongMaximum() {
        database.execSQL("UPDATE `SearchPageCacheMetrics` "
            + "SET cache_hits=? WHERE id=1", new Object[]{Long.MAX_VALUE - 1});
        SearchPageStore.Request request = store.beginRequest("account", url(1));

        assertTrue(store.recordCacheHit(request));
        assertEquals(Long.MAX_VALUE, store.cacheMetrics().cacheHits);
        store.finishRequest(request);
    }

    @Test public void versionTwoRowsArePreservedButNotTrustedAsCollectionPages() {
        String identityHash = "a".repeat(64);
        String requestHash = "b".repeat(64);
        String payload = response(109, "legacy-page");
        database.execSQL("DROP TABLE `" + SearchPageStore.TABLE_NAME + "`");
        database.execSQL("DROP TABLE `SearchPageCacheMetrics`");
        database.execSQL("CREATE TABLE `" + SearchPageStore.TABLE_NAME + "` ("
            + "`identity_hash` TEXT NOT NULL, `request_hash` TEXT NOT NULL, `schema_version` INTEGER NOT NULL,"
            + "`page_count` INTEGER NOT NULL, `synced_at` INTEGER NOT NULL, `accessed_at` INTEGER NOT NULL,"
            + "`payload_bytes` INTEGER NOT NULL, `payload` TEXT NOT NULL, `write_token` INTEGER NOT NULL,"
            + "PRIMARY KEY (`identity_hash`, `request_hash`))");
        database.execSQL("CREATE TABLE `SearchPageCacheMetrics` (`id` INTEGER PRIMARY KEY CHECK (`id`=1),"
            + "`cache_hits` INTEGER NOT NULL DEFAULT 0, `cache_misses` INTEGER NOT NULL DEFAULT 0,"
            + "`refresh_successes` INTEGER NOT NULL DEFAULT 0, `refresh_failures` INTEGER NOT NULL DEFAULT 0,"
            + "`page_evictions` INTEGER NOT NULL DEFAULT 0)");
        database.execSQL("INSERT INTO `" + SearchPageStore.TABLE_NAME + "` VALUES(?,?,?,?,?,?,?,?,?)",
            new Object[]{identityHash, requestHash, 1, 8, 100, 100,
                payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, payload, 1});
        database.setVersion(2);

        SearchPageStore.initializeDatabase(database);

        assertEquals(3, database.getVersion());
        assertEquals(1, SearchPageStore.cachedPageCount(database));
        SearchPageStore.Request current = store.beginRequest(identityHash,
            "https://example.test/api/v2/search?query=legacy&page=1");
        assertNull(store.load(current, 200));
        store.finishRequest(current);
    }

    @Test public void lateOlderResponseCannotReplaceNewerPage() throws Exception {
        String url = "https://example.test/api/v2/search?query=term&page=1";
        SearchPageStore.Request older = store.beginRequest("public", url);
        SearchPageStore.Request newer = store.beginRequest("public", url);

        assertFalse(store.save(older, response(201, "old"), 3, 100));
        assertTrue(store.save(newer, response(202, "new"), 4, 200));

        SearchPageStore.Request read = store.beginRequest("public", url);
        SearchPageStore.CachedPage cached = store.load(read, 300);
        assertNotNull(cached);
        assertEquals(4, cached.pageCount);
        assertEquals("new", new JSONObject(cached.payload).getJSONArray("result")
            .getJSONObject(0).getString("english_title"));
        store.finishRequest(older);
        store.finishRequest(newer);
        store.finishRequest(read);
    }

    @Test public void successfulFirstPageRefreshInvalidatesOnlyItsCollectionAndOldRequests() {
        save("account-a", 2, 100, response(211, "old-page-two"));
        save("account-a", 1, 100, response(212, "other-collection"),
            "https://example.test/api/v2/search?query=other&page=1");
        save("account-b", 2, 100, response(213, "other-account"));
        SearchPageStore.Request stalePageTwo = store.beginRequest("account-a", url(2));
        SearchPageStore.Request firstPage = store.beginRequest("account-a", url(1));

        assertTrue(store.save(firstPage, response(214, "new-home"), 8, 200));
        assertFalse(store.save(stalePageTwo, response(215, "late-page-two"), 8, 300));
        assertNull(load("account-a", 2));
        assertNotNull(load("account-a", 1));
        assertNotNull(load("account-a", 1, "https://example.test/api/v2/search?query=other&page=1"));
        assertNotNull(load("account-b", 2));
        store.finishRequest(stalePageTwo);
        store.finishRequest(firstPage);
    }

    @Test public void failedFirstPageWriteRollsBackCollectionInvalidation() {
        save("account-a", 2, 100, response(221, "old-page-two"));
        SearchPageStore.Request firstPage = store.beginRequest("account-a", url(1));
        database.execSQL("CREATE TRIGGER reject_search_home BEFORE INSERT ON " + SearchPageStore.TABLE_NAME
            + " WHEN NEW.page_number=1 BEGIN SELECT RAISE(ABORT, 'fixture failure'); END");

        assertFalse(store.save(firstPage, response(222, "new-home"), 8, 200));
        assertNotNull(load("account-a", 2));

        store.finishRequest(firstPage);
    }

    @Test public void visitedPagesAreKeptStaleUntilCapacityPressure() {
        long now = System.currentTimeMillis();
        store = new SearchPageStore(database,
            new SearchPageStore.Limits(2, 1024 * 1024, 1024));
        save("public", 1, now - SearchPageStore.FRESHNESS_WINDOW_MILLIS - 1, response(301, "stale"));

        SearchPageStore.Request oldPage = store.beginRequest("public", url(1));
        assertNotNull(store.load(oldPage, now));
        store.finishRequest(oldPage);
        assertFalse(SearchPageStore.isFresh(now - SearchPageStore.FRESHNESS_WINDOW_MILLIS, now));

        save("public", 2, now, response(302, "fresh-one"));
        save("public", 3, now + 1, response(303, "fresh-two"));

        assertEquals(2, store.stats().pageCount);
        assertNull(load("public", 1));
        assertNotNull(load("public", 2));
        assertNotNull(load("public", 3));
        assertEquals(1, store.cacheMetrics().pageEvictions);
    }

    @Test public void globalPageAndByteLimitsAreEnforced() {
        store = new SearchPageStore(database, new SearchPageStore.Limits(2, 500, 1024));
        save("account-a", 1, 100, response(401, repeat('a', 64)));
        save("account-a", 2, 200, response(402, repeat('b', 64)));
        save("account-b", 1, 300, response(403, repeat('c', 64)));

        assertTrue(SearchPageStore.cachedPageCount(database) <= 2);
        assertTrue(SearchPageStore.cachedByteCount(database) <= 500);
        assertTrue(store.cacheMetrics().pageEvictions > 0);
    }

    @Test public void configuredByteQuotaCanRetainMoreThanTwoHundredSmallPages() {
        store = new SearchPageStore(database, SearchPageStore.Limits.DEFAULT);
        int pageLimit = SearchPageStore.Limits.DEFAULT.maxTotalPages;
        for (int index = 0; index <= pageLimit; index++) {
            String requestUrl = "https://example.test/api/v2/search?query=term-" + index + "&page=1";
            save("public", 1, index + 1, response(700 + index, "small"), requestUrl);
        }

        assertEquals(pageLimit, store.stats().pageCount);
        assertNull(load("public", 1,
            "https://example.test/api/v2/search?query=term-0&page=1"));
        assertNotNull(load("public", 1,
            "https://example.test/api/v2/search?query=term-" + pageLimit + "&page=1"));
        assertEquals(1, store.cacheMetrics().pageEvictions);
    }

    @Test public void hardPageAndPayloadLimitsRejectOversizedPages() {
        store = new SearchPageStore(database, new SearchPageStore.Limits(200, 1024 * 1024, 80));
        SearchPageStore.Request request = store.beginRequest("public", url(1));
        assertFalse(store.save(request, response(501, repeat('x', 512)), 1, 100));
        assertEquals(0, store.stats().pageCount);
        store.finishRequest(request);
    }

    @Test public void accountClearPreservesOtherPartitionsAndRejectsLateWrites() {
        save("account-a", 1, 100, response(601, "first"));
        save("account-b", 1, 100, response(602, "second"));
        save(null, 1, 100, response(603, "guest"));
        SearchPageStore.Request old = store.beginRequest("account-a", url(1));
        SearchPageStore.Request other = store.beginRequest("account-b", url(1));
        try {
            store.clearAccount("account-a");
            assertFalse(store.save(old, response(604, "late"), 1, 200));
            assertNull(load("account-a", 1));
            assertNotNull(store.load(other, 200));
            assertNotNull(load(null, 1));
        } finally {
            store.finishRequest(old);
            store.finishRequest(other);
        }
    }

    @Test public void clearingInvalidatesPendingWritesAndKeepsAggregateMetrics() {
        SearchPageStore.Request request = store.beginRequest("public", url(1));
        assertNull(store.load(request, 100));
        assertTrue(store.recordRefreshSuccess(request));
        assertTrue(store.save(request, response(601, "title"), 1, 100));

        SearchPageStore.markClearPending();
        assertNull(store.load(request, 200));
        assertFalse(store.save(request, response(602, "late"), 1, 200));
        store.clearAll();

        assertEquals(0, store.stats().pageCount);
        assertEquals(1, store.cacheMetrics().cacheMisses);
        assertEquals(1, store.cacheMetrics().refreshSuccesses);
        assertFalse(store.save(request, response(603, "late"), 1, 300));
        store.finishRequest(request);
    }

    @Test public void configuredQuotaAcceptsOnlySupportedValues() {
        assertEquals(32L * 1024 * 1024, SearchPageStore.Limits.bytesForValue("32"));
        assertEquals(64L * 1024 * 1024, SearchPageStore.Limits.bytesForValue("64"));
        assertEquals(128L * 1024 * 1024, SearchPageStore.Limits.bytesForValue("128"));
        assertEquals(64L * 1024 * 1024, SearchPageStore.Limits.bytesForValue("invalid"));
    }

    @Test public void loweringGlobalByteQuotaEvictsOldestCollectionsInOneTrimPass() {
        long now = System.currentTimeMillis();
        store = new SearchPageStore(database,
            new SearchPageStore.Limits(100, Long.MAX_VALUE, 1024));
        for (int index = 1; index <= 20; index++) {
            String requestUrl = "https://example.test/api/v2/search?query=term-" + index + "&page=1";
            SearchPageStore.Request request = store.beginRequest("account", requestUrl);
            assertTrue(store.save(request, response(2000 + index, "same-title"), 8, now - 1000 + index));
            store.finishRequest(request);
        }
        long totalBytes = store.stats().bytes;
        assertEquals(0, totalBytes % 20);

        store = new SearchPageStore(database,
            new SearchPageStore.Limits(100, totalBytes / 4, 1024));
        store.trimToLimits();

        assertEquals(5, store.stats().pageCount);
        for (int index = 1; index <= 15; index++) {
            assertNull(load("account", 1,
                "https://example.test/api/v2/search?query=term-" + index + "&page=1"));
        }
        for (int index = 16; index <= 20; index++) {
            assertNotNull(load("account", 1,
                "https://example.test/api/v2/search?query=term-" + index + "&page=1"));
        }
        assertEquals(15, store.cacheMetrics().pageEvictions);
    }

    private void save(String identity, int page, long syncedAt, String json) {
        save(identity, page, syncedAt, json, url(page));
    }

    private void save(String identity, int page, long syncedAt, String json, String requestUrl) {
        SearchPageStore.Request request = store.beginRequest(identity, requestUrl);
        assertTrue(store.save(request, json, 8, syncedAt));
        store.finishRequest(request);
    }

    private SearchPageStore.CachedPage load(String identity, int page) {
        return load(identity, page, url(page));
    }

    private SearchPageStore.CachedPage load(String identity, int page, String requestUrl) {
        SearchPageStore.Request request = store.beginRequest(identity, requestUrl);
        SearchPageStore.CachedPage result = store.load(request, System.currentTimeMillis());
        store.finishRequest(request);
        return result;
    }

    private static String url(int page) {
        return "https://example.test/api/v2/search?query=term&page=" + page;
    }

    private static String response(int id, String title) {
        return "{\"num_pages\":8,\"result\":[{\"id\":" + id
            + ",\"english_title\":\"" + title + "\",\"private_note\":\"not cached\"}]}";
    }

    private static String repeat(char value, int count) {
        StringBuilder result = new StringBuilder(count);
        for (int index = 0; index < count; index++) result.append(value);
        return result.toString();
    }
}
