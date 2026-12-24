package com.theskyc.nreader.async.database;

import android.app.Application;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.theskyc.nreader.R;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import okhttp3.HttpUrl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class OnlineFavoritePageStoreTest {
    private SQLiteDatabase database;
    private OnlineFavoritePageStore store;

    @Before public void setUp() {
        database = SQLiteDatabase.create(null);
        OnlineFavoritePageStore.createTable(database);
        store = new OnlineFavoritePageStore(database);
    }

    @After public void tearDown() {
        database.close();
    }

    @Test public void unsupportedVersionPreservesPagesAndInvalidationMarkers() throws Exception {
        String identity = "future-version-account";
        String url = "https://example.test/favorites?page=2";
        save(identity, url, 100, response(201, "preserved"));
        database.execSQL("INSERT INTO OnlineFavoriteLegacyInvalidations VALUES ('identity', 'collection')");
        database.setVersion(99);
        try {
            OnlineFavoritePageStore.initializeDatabase(database);
            org.junit.Assert.fail("Unsupported cache versions must not be reset");
        } catch (IllegalStateException expected) {
            assertEquals(99, database.getVersion());
        }
        assertNotNull(load(identity, url));
        try (Cursor cursor = database.rawQuery("SELECT COUNT(*) FROM OnlineFavoriteLegacyInvalidations", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals(1, cursor.getInt(0));
        }
    }

    @Test public void cacheIsScopedToIdentityAndCompleteRequestUrl() throws Exception {
        String identity = "account-a";
        String url = "https://nhentai.net/api/v2/favorites?page=2&q=artist";
        OnlineFavoritePageStore.Request write = store.beginRequest(identity, url);
        assertTrue(store.save(write, response(201, "cached"), 5, 100));
        store.finishRequest(write);

        OnlineFavoritePageStore.Request sameAccount = store.beginRequest(identity, url);
        OnlineFavoritePageStore.CachedPage cached = store.load(sameAccount, 200);
        assertNotNull(cached);
        assertEquals(5, cached.pageCount);
        assertEquals(100, cached.syncedAt);
        store.finishRequest(sameAccount);

        OnlineFavoritePageStore.Request otherAccount = store.beginRequest("account-b", url);
        assertNull(store.load(otherAccount, 300));
        store.finishRequest(otherAccount);

        OnlineFavoritePageStore.Request otherQuery = store.beginRequest(identity,
            "https://nhentai.net/api/v2/favorites?page=2&q=group");
        assertNull(store.load(otherQuery, 400));
        store.finishRequest(otherQuery);
    }

    @Test public void metricsPersistAsAggregatedCacheActivity() {
        OnlineFavoritePageStore.Request miss = store.beginRequest("account-a",
            "https://example.test/favorites?page=1");
        assertNull(store.load(miss, 100));
        store.finishRequest(miss);
        assertTrue(store.recordCacheHit(miss));
        assertTrue(store.recordRefreshSuccess(miss));
        assertTrue(store.recordRefreshFailure(miss));

        store = new OnlineFavoritePageStore(database);
        OnlineFavoritePageStore.CacheMetrics metrics = store.cacheMetrics();
        assertEquals(1, metrics.cacheHits);
        assertEquals(1, metrics.cacheMisses);
        assertEquals(1, metrics.refreshSuccesses);
        assertEquals(1, metrics.refreshFailures);
        assertEquals(0, metrics.cachedFallbacks);
        assertEquals(0, metrics.pageEvictions);

        OnlineFavoritePageStore.Request stale = store.beginRequest("account-a",
            "https://example.test/favorites?page=2");
        OnlineFavoritePageStore.Request current = store.beginRequest("account-a",
            "https://example.test/favorites?page=2");
        assertFalse(store.recordRefreshFailure(stale));
        assertEquals(1, store.cacheMetrics().refreshFailures);
        store.finishRequest(stale);
        store.finishRequest(current);
    }

    @Test public void metricIncrementSaturatesAtLongMaximum() {
        database.execSQL("UPDATE `OnlineFavoritePageCacheMetrics` "
            + "SET cache_hits=? WHERE id=1", new Object[]{Long.MAX_VALUE - 1});
        OnlineFavoritePageStore.Request request = store.beginRequest("account-a",
            "https://example.test/favorites?page=1");

        assertTrue(store.recordCacheHit(request));
        assertEquals(Long.MAX_VALUE, store.cacheMetrics().cacheHits);
        store.finishRequest(request);
    }

    @Test public void maintenanceReclaimsAllIncrementalVacuumPages() throws Exception {
        File file = File.createTempFile("favorite-cache-vacuum", ".db",
            RuntimeEnvironment.getApplication().getCacheDir());
        SQLiteDatabase fileDatabase = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null,
            SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.CREATE_IF_NECESSARY);
        try {
            OnlineFavoritePageStore.initializeDatabase(fileDatabase);
            assertEquals(2, pragmaInt(fileDatabase, "auto_vacuum"));
            OnlineFavoritePageStore fileStore = new OnlineFavoritePageStore(fileDatabase);
            ContentValues values = new ContentValues();
            values.put("identity_hash", "a".repeat(64));
            values.put("request_hash", "b".repeat(64));
            values.put("schema_version", 1);
            values.put("page_count", 1);
            values.put("synced_at", 1);
            values.put("accessed_at", 1);
            values.put("payload_bytes", 8192);
            values.put("payload", "x".repeat(8192));
            values.put("write_token", 1);
            values.put("collection_hash", "c".repeat(64));
            values.put("page_number", 1);
            fileDatabase.beginTransaction();
            try {
                for (int i = 0; i < 18; i++) {
                    values.put("request_hash", String.format(java.util.Locale.ROOT, "%064x", i + 1));
                    assertTrue(fileDatabase.insert(OnlineFavoritePageStore.TABLE_NAME, null, values) > 0);
                }
                fileDatabase.setTransactionSuccessful();
            } finally {
                fileDatabase.endTransaction();
            }
            fileDatabase.delete(OnlineFavoritePageStore.TABLE_NAME, null, null);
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

    @Test public void versionFourUpgradePreservesPagesAndExistingMetrics() throws Exception {
        String identity = "upgrade-v4-account";
        String url = "https://example.test/favorites?page=8";
        save(identity, url, 100, response(205, "preserved"));
        database.execSQL("UPDATE `OnlineFavoritePageCacheMetrics` SET `cache_hits`=4, `refresh_failures`=2");
        database.execSQL("ALTER TABLE `OnlineFavoritePageCacheMetrics` RENAME TO `MetricsBeforeFallbacks`");
        database.execSQL("CREATE TABLE `OnlineFavoritePageCacheMetrics` ("
            + "`id` INTEGER PRIMARY KEY CHECK (`id`=1), `cache_hits` INTEGER NOT NULL DEFAULT 0,"
            + "`cache_misses` INTEGER NOT NULL DEFAULT 0, `refresh_successes` INTEGER NOT NULL DEFAULT 0,"
            + "`refresh_failures` INTEGER NOT NULL DEFAULT 0, `page_evictions` INTEGER NOT NULL DEFAULT 0)");
        database.execSQL("INSERT INTO `OnlineFavoritePageCacheMetrics`"
            + " SELECT `id`, `cache_hits`, `cache_misses`, `refresh_successes`, `refresh_failures`, `page_evictions`"
            + " FROM `MetricsBeforeFallbacks`");
        database.execSQL("DROP TABLE `MetricsBeforeFallbacks`");
        database.setVersion(4);

        OnlineFavoritePageStore.initializeDatabase(database);

        assertEquals(5, database.getVersion());
        assertNotNull(load(identity, url));
        assertEquals(4, store.cacheMetrics().cacheHits);
        assertEquals(2, store.cacheMetrics().refreshFailures);
        assertEquals(0, store.cacheMetrics().cachedFallbacks);
    }

    @Test public void databaseUpgradePreservesPagesAndAddsMetrics() throws Exception {
        String identity = "upgrade-account";
        String url = "https://example.test/favorites?page=4";
        OnlineFavoritePageStore.Request write = store.beginRequest(identity, url);
        assertTrue(store.save(write, response(204, "preserved"), 6, 100));
        store.finishRequest(write);
        database.execSQL("DROP TABLE IF EXISTS `OnlineFavoritePageCacheMetrics`");
        database.setVersion(1);

        OnlineFavoritePageStore.initializeDatabase(database);

        assertEquals(5, database.getVersion());
        OnlineFavoritePageStore.Request read = store.beginRequest(identity, url);
        OnlineFavoritePageStore.CachedPage cached = store.load(read, 200);
        assertNotNull(cached);
        assertEquals("preserved", new JSONObject(cached.payload)
            .getJSONArray("result").getJSONObject(0).getString("english_title"));
        assertEquals(0, store.cacheMetrics().cacheHits);
        assertEquals(0, store.cacheMetrics().cacheMisses);
        store.finishRequest(read);
    }

    @Test public void versionTwoUpgradeAddsPageGroupingAndPreservesCachedRows() {
        SQLiteDatabase legacy = SQLiteDatabase.create(null);
        try {
            legacy.execSQL("CREATE TABLE `OnlineFavoritePages` ("
                + "`identity_hash` TEXT NOT NULL, `request_hash` TEXT NOT NULL,"
                + "`schema_version` INTEGER NOT NULL, `page_count` INTEGER NOT NULL,"
                + "`synced_at` INTEGER NOT NULL, `accessed_at` INTEGER NOT NULL,"
                + "`payload_bytes` INTEGER NOT NULL, `payload` TEXT NOT NULL,"
                + "`write_token` INTEGER NOT NULL,"
                + "PRIMARY KEY (`identity_hash`, `request_hash`))");
            String payload = GalleryPageCachePayload.create(response(930, "preserved"), 4);
            ContentValues values = new ContentValues();
            values.put("identity_hash", "legacy-identity-hash");
            values.put("request_hash", "legacy-request-hash");
            values.put("schema_version", GalleryPageCachePayload.SCHEMA_VERSION);
            values.put("page_count", 4);
            values.put("synced_at", 100);
            values.put("accessed_at", 100);
            values.put("payload_bytes", payload.getBytes(StandardCharsets.UTF_8).length);
            values.put("payload", payload);
            values.put("write_token", 1);
            assertTrue(legacy.insert(OnlineFavoritePageStore.TABLE_NAME, null, values) > 0);
            legacy.setVersion(2);

            OnlineFavoritePageStore.initializeDatabase(legacy);

            assertEquals(5, legacy.getVersion());
            assertEquals(1, OnlineFavoritePageStore.cachedPageCount(legacy));
            assertTrue(hasColumn(legacy, "collection_hash"));
            assertTrue(hasColumn(legacy, "page_number"));
        } finally {
            legacy.close();
        }
    }

    @Test public void versionThreeUpgradeCreatesLegacyInvalidationTableAndPreservesRows() {
        String identity = "upgrade-v3-account";
        String pageUrl = "https://example.test/favorites?page=2";
        save(identity, pageUrl, 100, responseWithIds("preserved", 9));
        database.execSQL("DROP TABLE IF EXISTS `OnlineFavoriteLegacyInvalidations`");
        database.setVersion(3);

        OnlineFavoritePageStore.initializeDatabase(database);

        assertEquals(5, database.getVersion());
        assertNotNull(load(identity, pageUrl));
        try (android.database.Cursor cursor = database.rawQuery(
            "SELECT COUNT(*) FROM `OnlineFavoriteLegacyInvalidations`", null)) {
            assertTrue(cursor.moveToFirst());
        }
    }

    @Test public void versionThreeEncodedQueryPagesRemainAvailableAfterUpgrade() throws Exception {
        String identity = "upgrade-v3-encoded";
        String firstPageUrl = "https://example.test/favorites?page=1&q=red+blue%2Fgreen";
        String secondPageUrl = "https://example.test/favorites?page=2&q=red+blue%2Fgreen";
        save(identity, firstPageUrl, 100, responseWithIds("first", 9, 10));
        save(identity, secondPageUrl, 200, responseWithIds("second", 11));
        simulateVersionThreeGrouping(firstPageUrl);

        OnlineFavoritePageStore.initializeDatabase(database);

        assertNotNull(load(identity, firstPageUrl));
        assertNotNull(load(identity, secondPageUrl));
    }

    @Test public void versionThreeEncodedQueryLaterPagesInvalidateWhenFirstPageChanges() throws Exception {
        String identity = "upgrade-v3-changed";
        String firstPageUrl = "https://example.test/favorites?page=1&q=red+blue%2Fgreen";
        String secondPageUrl = "https://example.test/favorites?page=2&q=red+blue%2Fgreen";
        save(identity, firstPageUrl, 100, responseWithIds("first", 9, 10));
        save(identity, secondPageUrl, 200, responseWithIds("second", 11));
        simulateVersionThreeGrouping(firstPageUrl);

        OnlineFavoritePageStore.initializeDatabase(database);
        save(identity, firstPageUrl, 300, responseWithIds("changed", 10, 9));

        assertNull(load(identity, secondPageUrl));
    }

    @Test public void changedFirstPageInvalidatesOlderDeliveredFirstPage() {
        String identity = "displayed-first-account";
        String firstPageUrl = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore.Request old = store.beginRequest(identity, firstPageUrl);
        assertEquals(OnlineFavoritePageStore.NetworkPageResult.SAVED,
            store.saveNetworkPage(old, responseWithIds("old", 11, 12), 2, 100));
        store.finishRequest(old);
        assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(old));

        OnlineFavoritePageStore.Request changed = store.beginRequest(identity, firstPageUrl);
        assertTrue(store.save(changed, responseWithIds("changed", 12, 11), 2, 200));
        assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(old));
        assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(changed));
        store.finishRequest(changed);
    }

    @Test public void changingFirstPageOrderInvalidatesLaterPagesInTheSameCollection() {
        String identity = "ordered-account";
        String firstPageUrl = "https://example.test/favorites?page=1&sort=popular";
        String secondPageUrl = "https://example.test/favorites?page=2&sort=popular";
        save(identity, firstPageUrl, 100, responseWithIds("old", 11, 12));
        save(identity, secondPageUrl, 200, responseWithIds("page-two", 13, 14));

        save(identity, firstPageUrl, 300, responseWithIds("new", 12, 11));

        assertNotNull(load(identity, firstPageUrl));
        assertNull(load(identity, secondPageUrl));
        assertEquals(0, store.cacheMetrics().pageEvictions);
    }

    @Test public void changedFirstPageRejectsLegacyLaterPageWithEncodedSearchQuery() {
        String identity = "legacy-search-account";
        String firstPageUrl = "https://example.test/favorites?page=1&q=red+blue%2Fgreen";
        String secondPageUrl = "https://example.test/favorites?page=2&q=red+blue%2Fgreen";
        save(identity, firstPageUrl, 100, responseWithIds("old", 11, 12));
        save(identity, secondPageUrl, 200, responseWithIds("page-two", 13, 14));
        database.execSQL("UPDATE `OnlineFavoritePages` SET `collection_hash`='', `page_number`=0");
        database.setVersion(2);
        OnlineFavoritePageStore.initializeDatabase(database);

        save(identity, firstPageUrl, 300, responseWithIds("new", 12, 11));

        assertNull(load(identity, secondPageUrl));
    }

    @Test public void legacyMarkersDisappearAfterLastLegacyPageAndAccountClear() {
        String first = "https://example.test/favorites?page=1";
        String second = "https://example.test/favorites?page=2";
        for (String identity : new String[]{"legacy-clear-a", "legacy-clear-b"}) {
            save(identity, first, 100, responseWithIds("old", 1, 2));
            save(identity, second, 100, responseWithIds("next", 3));
        }
        database.execSQL("UPDATE `OnlineFavoritePages` SET collection_hash='', page_number=0 WHERE page_number=2");
        save("legacy-clear-a", first, 200, responseWithIds("changed", 2, 1));
        save("legacy-clear-b", first, 200, responseWithIds("changed", 2, 1));
        assertEquals(2, android.database.DatabaseUtils.longForQuery(database,
            "SELECT COUNT(*) FROM `OnlineFavoriteLegacyInvalidations`", null));

        assertNull(load("legacy-clear-a", second));
        assertEquals(1, android.database.DatabaseUtils.longForQuery(database,
            "SELECT COUNT(*) FROM `OnlineFavoriteLegacyInvalidations`", null));
        store.clearAccount("legacy-clear-b");
        assertEquals(0, android.database.DatabaseUtils.longForQuery(database,
            "SELECT COUNT(*) FROM `OnlineFavoriteLegacyInvalidations`", null));
    }

    @Test public void legacyMarkerCapacityCollapsesToWildcard() {
        String identity = "legacy-marker-capacity";
        String first = "https://example.test/favorites?page=1&q=changed";
        String other = "https://example.test/favorites?page=2&q=other";
        save(identity, first, 100, responseWithIds("old", 1, 2));
        save(identity, other, 100, responseWithIds("next", 3));
        database.execSQL("UPDATE `OnlineFavoritePages` SET collection_hash='', page_number=0 WHERE page_number=2");
        String identityHash;
        try (android.database.Cursor cursor = database.rawQuery("SELECT identity_hash FROM `OnlineFavoritePages` LIMIT 1", null)) {
            assertTrue(cursor.moveToFirst());
            identityHash = cursor.getString(0);
        }
        for (int index = 0; index < 200; index++) {
            ContentValues values = new ContentValues();
            values.put("identity_hash", identityHash);
            values.put("collection_hash", "marker-" + index);
            assertTrue(database.insert("OnlineFavoriteLegacyInvalidations", null, values) >= 0);
        }
        save(identity, first, 200, responseWithIds("changed", 2, 1));
        assertEquals(1, android.database.DatabaseUtils.longForQuery(database,
            "SELECT COUNT(*) FROM `OnlineFavoriteLegacyInvalidations` WHERE collection_hash='*'", null));
        assertNull(load(identity, other));
        assertEquals(0, android.database.DatabaseUtils.longForQuery(database,
            "SELECT COUNT(*) FROM `OnlineFavoriteLegacyInvalidations`", null));
    }

    @Test public void failureToInsertLegacyMarkerRollsBackFirstPageChange() {
        String identity = "legacy-marker-failure";
        String first = "https://example.test/favorites?page=1";
        String second = "https://example.test/favorites?page=2";
        save(identity, first, 100, responseWithIds("old", 1, 2));
        save(identity, second, 100, responseWithIds("next", 3));
        database.execSQL("UPDATE `OnlineFavoritePages` SET collection_hash='', page_number=0 WHERE page_number=2");
        database.execSQL("CREATE TRIGGER reject_marker BEFORE INSERT ON OnlineFavoriteLegacyInvalidations "
            + "BEGIN SELECT RAISE(IGNORE); END");
        OnlineFavoritePageStore.Request changed = store.beginRequest(identity, first);
        assertEquals(OnlineFavoritePageStore.NetworkPageResult.FAILED,
            store.saveNetworkPage(changed, responseWithIds("changed", 2, 1), 8, 200));
        store.finishRequest(changed);
        assertNotNull(load(identity, first));
        assertNotNull(load(identity, second));
    }

    @Test public void unchangedFirstPageKeepsLegacyLaterPageAfterRefresh() {
        String identity = "legacy-unchanged-account";
        String firstPageUrl = "https://example.test/favorites?page=1&q=red+blue";
        String secondPageUrl = "https://example.test/favorites?page=2&q=red+blue";
        save(identity, firstPageUrl, 100, responseWithIds("old", 15, 16));
        save(identity, secondPageUrl, 200, responseWithIds("next", 17, 18));
        database.execSQL("UPDATE `OnlineFavoritePages` SET `collection_hash`='', `page_number`=0");
        database.setVersion(2);
        OnlineFavoritePageStore.initializeDatabase(database);

        save(identity, firstPageUrl, 300, responseWithIds("updated", 15, 16));

        assertNotNull(load(identity, secondPageUrl));
    }

    @Test public void changedFirstPageInvalidatesLegacyPagesDespiteClockChangeAndFirstPageRemoval() {
        String identity = "legacy-clock-account";
        String firstPageUrl = "https://example.test/favorites?page=1&q=red+blue";
        String secondPageUrl = "https://example.test/favorites?page=2&q=red+blue";
        String otherPageUrl = "https://example.test/favorites?page=2&q=other";
        save(identity, firstPageUrl, 500, responseWithIds("old", 15, 16));
        save(identity, secondPageUrl, 600, responseWithIds("next", 17, 18));
        save(identity, otherPageUrl, 600, responseWithIds("other", 19, 20));
        database.execSQL("UPDATE `OnlineFavoritePages` SET `collection_hash`='', `page_number`=0");
        database.setVersion(2);
        OnlineFavoritePageStore.initializeDatabase(database);

        save(identity, firstPageUrl, 100, responseWithIds("new", 16, 15));
        OnlineFavoritePageStore.Request first = store.beginRequest(identity, firstPageUrl);
        store.delete(first);
        store.finishRequest(first);

        assertNull(load(identity, secondPageUrl));
        assertNotNull(load(identity, otherPageUrl));
    }

    @Test public void staleRequestCannotDeletePageWrittenAfterAccountClear() {
        String identity = "stale-delete-account";
        String url = "https://example.test/favorites?page=1";
        save(identity, url, 100, response(41, "old"));
        OnlineFavoritePageStore.Request stale = store.beginRequest(identity, url);
        assertNotNull(store.load(stale, 101));
        store.clearAccount(identity);
        save(identity, url, 102, response(42, "new"));
        store.delete(stale);
        assertNotNull(load(identity, url));
        store.finishRequest(stale);
    }

    @Test public void unchangedFirstPageOrderKeepsLaterPagesAndOtherSorts() {
        String identity = "stable-order-account";
        String firstPageUrl = "https://example.test/favorites?page=1&sort=popular";
        String popularPageUrl = "https://example.test/favorites?page=2&sort=popular";
        String recentPageUrl = "https://example.test/favorites?page=2&sort=recent";
        save(identity, firstPageUrl, 100, responseWithIds("old-title", 21, 22));
        save(identity, popularPageUrl, 200, responseWithIds("popular-page", 23));
        save(identity, recentPageUrl, 200, responseWithIds("recent-page", 24));

        save(identity, firstPageUrl, 300, responseWithIds("updated-title", 21, 22));

        assertNotNull(load(identity, popularPageUrl));
        assertNotNull(load(identity, recentPageUrl));
    }

    @Test public void changingFirstPageCountInvalidatesLaterPagesEvenWhenOrderIsStable() {
        String identity = "page-count-account";
        String firstPageUrl = "https://example.test/favorites?page=1&sort=popular";
        String secondPageUrl = "https://example.test/favorites?page=2&sort=popular";
        save(identity, firstPageUrl, 100, responseWithIds("page-one", 25, 26));
        save(identity, secondPageUrl, 200, responseWithIds("page-two", 27, 28));

        OnlineFavoritePageStore.Request refresh = store.beginRequest(identity, firstPageUrl);
        assertTrue(store.save(refresh, responseWithIds("page-one", 25, 26), 3, 300));
        store.finishRequest(refresh);

        assertNull(load(identity, secondPageUrl));
    }

    @Test public void savingFirstPageWithoutPreviousSnapshotInvalidatesLaterPages() {
        String identity = "missing-first-page-account";
        String firstPageUrl = "https://example.test/favorites?page=1&sort=popular";
        String secondPageUrl = "https://example.test/favorites?page=2&sort=popular";
        save(identity, secondPageUrl, 100, responseWithIds("page-two", 29, 30));

        save(identity, firstPageUrl, 200, responseWithIds("page-one", 25, 26));

        assertNull(load(identity, secondPageUrl));
    }

    @Test public void orderChangeRejectsAnInFlightLaterPageWrite() {
        String identity = "pending-page-account";
        String firstPageUrl = "https://example.test/favorites?page=1&sort=popular";
        String secondPageUrl = "https://example.test/favorites?page=2&sort=popular";
        save(identity, firstPageUrl, 100, responseWithIds("old", 31, 32));
        OnlineFavoritePageStore.Request pending = store.beginRequest(identity, secondPageUrl);

        save(identity, firstPageUrl, 200, responseWithIds("new", 32, 31));

        assertFalse(store.save(pending, responseWithIds("stale-page-two", 33), 4, 300));
        store.finishRequest(pending);
        assertNull(load(identity, secondPageUrl));
    }

    @Test public void samePageRequestsKeepIndependentDeliveryValidity() {
        String url = "https://example.test/favorites?page=2";
        OnlineFavoritePageStore.Request older = store.beginRequest("independent-account", url);
        OnlineFavoritePageStore.Request newer = store.beginRequest("independent-account", url);

        assertFalse(store.isCurrent(older));
        assertTrue(store.isCurrent(newer));
        assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(older));
        assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(newer));
        store.finishRequest(older);
        store.finishRequest(newer);
    }

    @Test public void newerSuccessfulFirstPageInvalidatesOlderQueuedDelivery() {
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore.Request older = store.beginRequest("ordered-delivery-account", url);
        OnlineFavoritePageStore.Request newer = store.beginRequest("ordered-delivery-account", url);

        assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(older));
        assertEquals(OnlineFavoritePageStore.NetworkPageResult.SAVED,
            store.saveNetworkPage(newer, responseWithIds("new", 45), 2, 200));

        assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(older));
        assertEquals(OnlineFavoritePageStore.NetworkPageResult.INVALIDATED,
            store.saveNetworkPage(older, responseWithIds("old", 44), 2, 300));
        assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(newer));
        store.finishRequest(older);
        store.finishRequest(newer);
    }

    @Test public void olderChangedFirstPageInvalidatesNewerCachedDeliveryButKeepsItsNetworkResultValid() {
        String identity = "concurrent-first-cache-account";
        String url = "https://example.test/favorites?page=1";
        save(identity, url, 100, responseWithIds("old", 45));
        OnlineFavoritePageStore.Request older = store.beginRequest(identity, url);
        OnlineFavoritePageStore.Request newer = store.beginRequest(identity, url);
        assertNotNull(store.load(newer, 150));

        assertEquals(OnlineFavoritePageStore.NetworkPageResult.NOT_CACHED,
            store.saveNetworkPage(older, responseWithIds("changed", 46), 8, 200));

        assertFalse(OnlineFavoritePageStore.isCachedDeliveryCurrent(newer));
        assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(newer));
        assertEquals(OnlineFavoritePageStore.NetworkPageResult.SAVED,
            store.saveNetworkPage(newer, responseWithIds("latest", 47), 8, 300));
        store.finishRequest(older);
        store.finishRequest(newer);
    }

    @Test public void networkPageRefusesToPublishFromAnOuterTransaction() {
        String identity = "outer-transaction-account";
        String firstPageUrl = "https://example.test/favorites?page=1";
        String secondPageUrl = "https://example.test/favorites?page=2";
        save(identity, firstPageUrl, 100, responseWithIds("old", 46));
        save(identity, secondPageUrl, 150, responseWithIds("later", 47));
        OnlineFavoritePageStore.Request queued = store.beginRequest(identity, secondPageUrl);
        OnlineFavoritePageStore.Request first = store.beginRequest(identity, firstPageUrl);
        database.beginTransaction();
        try {
            assertEquals(OnlineFavoritePageStore.NetworkPageResult.FAILED,
                store.saveNetworkPage(first, responseWithIds("new", 48), 8, 200));
        } finally {
            database.endTransaction();
        }

        assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(queued));
        assertNotNull(load(identity, secondPageUrl));
        store.finishRequest(queued);
        store.finishRequest(first);
    }

    @Test public void queuedDeliveryRemainsTrackedAfterRequestFinishesAndStatePressure() {
        String identity = "queued-delivery-account";
        String firstPageUrl = "https://example.test/favorites?page=1";
        String secondPageUrl = "https://example.test/favorites?page=2";
        save(identity, firstPageUrl, 100, responseWithIds("old", 41, 42));
        OnlineFavoritePageStore.Request queued = store.beginRequest(identity, secondPageUrl);
        store.finishRequest(queued);
        for (int index = 0; index < 300; index++) {
            OnlineFavoritePageStore.Request other = store.beginRequest(identity,
                "https://example.test/favorites?page=" + (index + 3));
            store.finishRequest(other);
        }

        save(identity, firstPageUrl, 200, responseWithIds("new", 42, 41));

        assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(queued));
    }

    @Test public void nonCacheableChangedFirstPageInvalidatesLaterPageAndDelivery() {
        String identity = "uncacheable-account";
        String firstPageUrl = "https://example.test/favorites?page=1";
        String secondPageUrl = "https://example.test/favorites?page=2";
        save(identity, firstPageUrl, 100, responseWithIds("old", 51, 52));
        save(identity, secondPageUrl, 150, responseWithIds("next", 53));
        OnlineFavoritePageStore.Request pending = store.beginRequest(identity, secondPageUrl);
        OnlineFavoritePageStore.Request refresh = store.beginRequest(identity, firstPageUrl);
        StringBuilder tags = new StringBuilder();
        for (int index = 0; index < 257; index++) {
            if (index > 0) tags.append(',');
            tags.append(index + 1);
        }
        String response = "{\"result\":[{\"id\":52,\"tag_ids\":[" + tags + "]},{\"id\":51}]}";

        assertFalse(store.save(refresh, response, 8, 200));

        assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(pending));
        assertNull(load(identity, secondPageUrl));
        assertNull(load(identity, firstPageUrl));
        store.finishRequest(pending);
        store.finishRequest(refresh);
    }

    @Test public void failedFirstPageTransactionKeepsLaterPageAndDeliveryValid() {
        String identity = "rollback-account";
        String firstPageUrl = "https://example.test/favorites?page=1";
        String secondPageUrl = "https://example.test/favorites?page=2";
        save(identity, firstPageUrl, 100, responseWithIds("old", 61, 62));
        save(identity, secondPageUrl, 150, responseWithIds("next", 63));
        OnlineFavoritePageStore.Request pending = store.beginRequest(identity, secondPageUrl);
        OnlineFavoritePageStore.Request refresh = store.beginRequest(identity, firstPageUrl);
        database.execSQL("CREATE TRIGGER fail_favorite_insert BEFORE INSERT ON OnlineFavoritePages "
            + "BEGIN SELECT RAISE(ABORT, 'test failure'); END");

        assertFalse(store.save(refresh, responseWithIds("new", 62, 61), 8, 200));

        assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(pending));
        assertNotNull(load(identity, secondPageUrl));
        store.finishRequest(pending);
        store.finishRequest(refresh);
    }

    @Test public void lateOlderResponseCannotReplaceNewerPage() throws Exception {
        String url = "https://nhentai.net/api/v2/favorites?page=1";
        OnlineFavoritePageStore.Request older = store.beginRequest("account", url);
        OnlineFavoritePageStore.Request newer = store.beginRequest("account", url);

        assertFalse(store.save(older, response(202, "old"), 3, 100));
        assertTrue(store.save(newer, response(203, "new"), 4, 200));
        store.finishRequest(older);
        store.finishRequest(newer);

        OnlineFavoritePageStore.Request read = store.beginRequest("account", url);
        OnlineFavoritePageStore.CachedPage cached = store.load(read, 300);
        assertNotNull(cached);
        assertEquals(4, cached.pageCount);
        JSONObject page = new JSONObject(cached.payload);
        assertEquals("new", page.getJSONArray("result").getJSONObject(0).getString("english_title"));
        store.finishRequest(read);
    }

    @Test public void cacheKeepsOnlyRequiredCardFields() throws Exception {
        String input = "{\"num_pages\":2,\"user\":\"private\",\"result\":[{"
            + "\"id\":204,\"media_id\":\"77\",\"thumbnail\":\"g/77.jpg\","
            + "\"english_title\":\"Title\",\"japanese_title\":\"題名\",\"num_pages\":12,"
            + "\"tag_ids\":[3],\"private_note\":\"do-not-cache\"}]}";
        OnlineFavoritePageStore.Request request = store.beginRequest("account", "https://example.test/favorites");
        assertTrue(store.save(request, input, 2, 100));
        OnlineFavoritePageStore.CachedPage cached = store.load(request, 200);
        assertNotNull(cached);
        assertFalse(cached.payload.contains("private"));
        assertFalse(cached.payload.contains("do-not-cache"));
        JSONObject item = new JSONObject(cached.payload).getJSONArray("result").getJSONObject(0);
        assertEquals(204, item.getInt("id"));
        assertEquals("Title", item.getString("english_title"));
        store.finishRequest(request);
    }

    @Test public void accountPageAndGlobalByteLimitsEvictLeastRecentlyUsedRows() {
        OnlineFavoritePageStore.Limits limits = new OnlineFavoritePageStore.Limits(2, 10, 450, 1024);
        store = new OnlineFavoritePageStore(database, limits);
        for (int page = 1; page <= 3; page++) {
            save("account-a", page, 100L * page, response(300 + page, repeat('a', 64)));
        }

        assertEquals(2, store.stats("account-a").pageCount);
        assertTrue(store.stats("account-a").bytes <= 450);

        save("account-b", 1, 400, response(400, repeat('b', 64)));
        assertTrue(OnlineFavoritePageStore.cachedPageCount(database) <= 10);
        assertTrue(OnlineFavoritePageStore.cachedByteCount(database) <= 450);
        assertTrue(store.stats("account-a").pageCount + store.stats("account-b").pageCount <= 2);
        assertTrue(store.cacheMetrics().pageEvictions > 0);
    }

    @Test public void globalPageCeilingRetainsUpTo1024VisitedPages() {
        store = new OnlineFavoritePageStore(database, OnlineFavoritePageStore.Limits.DEFAULT);
        for (int index = 0; index < 1025; index++) {
            save("account-" + index, 1, index, response(2000 + index, "p"));
        }

        assertEquals(1024, OnlineFavoritePageStore.cachedPageCount(database));
        assertNull(load("account-0", "https://example.test/favorites?page=1"));
        assertNotNull(load("account-1", "https://example.test/favorites?page=1"));
        assertNotNull(load("account-1024", "https://example.test/favorites?page=1"));
        assertEquals(1, store.cacheMetrics().pageEvictions);
    }

    @Test public void applyingLowerAccountLimitTrimsEveryAccount() {
        for (int page = 1; page <= 3; page++) {
            save("account-a", page, 100L * page, response(600 + page, "a" + page));
        }
        for (int page = 1; page <= 2; page++) {
            save("account-b", page, 100L * page, response(700 + page, "b" + page));
        }

        store = new OnlineFavoritePageStore(database,
            new OnlineFavoritePageStore.Limits(1, 10, 1024 * 1024, 1024));
        store.trimToLimits();

        assertEquals(1, store.stats("account-a").pageCount);
        assertEquals(1, store.stats("account-b").pageCount);
        assertEquals(3, store.cacheMetrics().pageEvictions);
    }

    @Test public void configuredLimitsAcceptOnlySupportedValues() {
        assertEquals(20, OnlineFavoritePageStore.Limits.accountPagesForValue("20"));
        assertEquals(35, OnlineFavoritePageStore.Limits.accountPagesForValue("35"));
        assertEquals(100, OnlineFavoritePageStore.Limits.accountPagesForValue("100"));
        assertEquals(50, OnlineFavoritePageStore.Limits.accountPagesForValue("invalid"));
        assertEquals(8L * 1024 * 1024, OnlineFavoritePageStore.Limits.bytesForValue("8"));
        assertEquals(16L * 1024 * 1024, OnlineFavoritePageStore.Limits.bytesForValue("16"));
        assertEquals(32L * 1024 * 1024, OnlineFavoritePageStore.Limits.bytesForValue("32"));
        assertEquals(64L * 1024 * 1024, OnlineFavoritePageStore.Limits.bytesForValue("64"));
        assertEquals(16L * 1024 * 1024, OnlineFavoritePageStore.Limits.bytesForValue("invalid"));
    }

    @Test public void cachedPageFreshnessUsesSoftTwentyFourHourBoundary() {
        long now = System.currentTimeMillis();
        assertTrue(OnlineFavoritePageStore.isFresh(
            now - OnlineFavoritePageStore.FRESHNESS_WINDOW_MILLIS + 1, now));
        assertFalse(OnlineFavoritePageStore.isFresh(
            now - OnlineFavoritePageStore.FRESHNESS_WINDOW_MILLIS, now));
        assertFalse(OnlineFavoritePageStore.isFresh(now + 1, now));
        assertFalse(OnlineFavoritePageStore.isFresh(0, now));
    }

    @Test public void stalePagesAreEvictedBeforeMoreRecentlyUsedFreshPages() {
        long now = System.currentTimeMillis();
        store = new OnlineFavoritePageStore(database,
            new OnlineFavoritePageStore.Limits(2, 10, 1024 * 1024, 1024));
        save("freshness-account", 1, now - OnlineFavoritePageStore.FRESHNESS_WINDOW_MILLIS - 1,
            response(910, "stale"));

        OnlineFavoritePageStore.Request staleRead = store.beginRequest("freshness-account",
            "https://example.test/favorites?page=1");
        assertNotNull(store.load(staleRead, now));
        store.finishRequest(staleRead);

        save("freshness-account", 2, now - 60 * 60 * 1000, response(911, "fresh-one"));
        save("freshness-account", 3, now, response(912, "fresh-two"));

        assertNull(loadPage("freshness-account", 1));
        assertNotNull(loadPage("freshness-account", 2));
        assertNotNull(loadPage("freshness-account", 3));
        assertEquals(1, store.cacheMetrics().pageEvictions);
    }

    @Test public void loweringGlobalByteQuotaEvictsOldestPagesInOneTrimPass() {
        String identity = "global-quota-trim";
        long now = System.currentTimeMillis();
        store = new OnlineFavoritePageStore(database,
            new OnlineFavoritePageStore.Limits(50, 100, Long.MAX_VALUE, 1024));
        for (int page = 1; page <= 20; page++) {
            save(identity, page, now - 1000 + page, response(1000 + page, "same-title"));
        }
        long totalBytes = store.stats(identity).bytes;
        assertEquals(0, totalBytes % 20);

        store = new OnlineFavoritePageStore(database,
            new OnlineFavoritePageStore.Limits(50, 100, totalBytes / 4, 1024));
        store.trimToLimits();

        assertEquals(5, store.stats(identity).pageCount);
        for (int page = 1; page <= 15; page++) assertNull(loadPage(identity, page));
        for (int page = 16; page <= 20; page++) assertNotNull(loadPage(identity, page));
        assertEquals(15, store.cacheMetrics().pageEvictions);
    }

    @Test public void inFlightWriterUsesUpdatedQuotaBeforeSaving() {
        Context context = RuntimeEnvironment.getApplication();
        SharedPreferences settings = context.getSharedPreferences("Settings", Context.MODE_PRIVATE);
        settings.edit()
            .putString(context.getString(R.string.preference_key_online_favorite_page_limit), "50")
            .putString(context.getString(R.string.preference_key_online_favorite_page_quota), "16")
            .commit();
        store = new OnlineFavoritePageStore(database, context);

        for (int page = 1; page <= 21; page++) {
            save("quota-race-account", page, page * 100L, response(800 + page, "title"));
        }
        settings.edit()
            .putString(context.getString(R.string.preference_key_online_favorite_page_limit), "20")
            .commit();
        save("quota-race-account", 22, 2200, response(822, "latest"));

        assertEquals(20, store.stats("quota-race-account").pageCount);
    }

    @Test public void clearingAccountInvalidatesPendingWritersAndKeepsOtherAccounts() throws Exception {
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore.Request pending = store.beginRequest("account-a", url);
        save("account-b", 1, 100, response(500, "other"));

        store.clearAccount("account-a");
        assertFalse(store.save(pending, response(501, "late"), 1, 200));
        assertEquals(0, store.stats("account-a").pageCount);
        assertEquals(1, store.stats("account-b").pageCount);
        store.finishRequest(pending);
    }

    @Test public void pendingInvalidationBlocksStaleReadsAndWritesUntilRowsAreCleared() {
        String identity = "account-pending-clear";
        String url = "https://example.test/favorites?page=1";
        save(identity, 1, 100, response(901, "stale"));

        OnlineFavoritePageStore.invalidateAccount(identity);
        OnlineFavoritePageStore.Request duringClear = store.beginRequest(identity, url);
        assertNull(store.load(duringClear, 200));
        assertFalse(store.save(duringClear, response(902, "early"), 1, 200));
        store.finishRequest(duringClear);

        store.clearInvalidatedAccount(identity);
        OnlineFavoritePageStore.Request afterClear = store.beginRequest(identity, url);
        assertNull(store.load(afterClear, 300));
        assertTrue(store.save(afterClear, response(903, "fresh"), 1, 300));
        assertNotNull(store.load(afterClear, 400));
        store.finishRequest(afterClear);
    }

    @Test public void failedAccountCleanupRollsBackPagesAndKeepsInvalidationPending() {
        String identity = "account-cleanup-failure";
        String url = "https://example.test/favorites?page=1";
        save(identity, url, 100, response(905, "before"));
        database.execSQL("INSERT INTO OnlineFavoriteLegacyInvalidations (identity_hash, collection_hash) "
            + "SELECT identity_hash, '*' FROM OnlineFavoritePages LIMIT 1");
        database.execSQL("CREATE TRIGGER fail_favorite_marker_delete BEFORE DELETE ON "
            + "OnlineFavoriteLegacyInvalidations BEGIN SELECT RAISE(ABORT, 'fixture failure'); END");
        OnlineFavoritePageStore.invalidateAccount(identity);
        try {
            try {
                store.clearInvalidatedAccount(identity);
                org.junit.Assert.fail("Expected marker deletion to fail");
            } catch (android.database.SQLException expected) {
                assertEquals(1, store.stats(identity).pageCount);
            }
            OnlineFavoritePageStore.Request blocked = store.beginRequest(identity, url);
            assertNull(store.load(blocked, 200));
            assertFalse(store.save(blocked, response(906, "premature"), 1, 200));
            store.finishRequest(blocked);
        } finally {
            database.execSQL("DROP TRIGGER fail_favorite_marker_delete");
            store.clearInvalidatedAccount(identity);
        }
        assertNull(load(identity, url));
    }

    @Test public void accountCleanupDoesNotReleaseInvalidationInsideOuterTransaction() {
        String identity = "account-outer-cleanup";
        String url = "https://example.test/favorites?page=1";
        save(identity, url, 100, response(907, "before"));
        OnlineFavoritePageStore.invalidateAccount(identity);
        database.beginTransaction();
        try {
            try {
                store.clearInvalidatedAccount(identity);
                org.junit.Assert.fail("Expected outer transaction to be rejected");
            } catch (IllegalStateException expected) {
                // The caller cannot make a pending invalidation durable in its own transaction.
            }
        } finally {
            database.endTransaction();
        }
        try {
            OnlineFavoritePageStore.Request blocked = store.beginRequest(identity, url);
            assertNull(store.load(blocked, 200));
            store.finishRequest(blocked);
        } finally {
            store.clearInvalidatedAccount(identity);
        }
    }

    @Test public void failedFullCleanupRollsBackAllAccountsAndKeepsPendingInvalidation() {
        String pendingIdentity = "account-full-cleanup-pending";
        String otherIdentity = "account-full-cleanup-other";
        String url = "https://example.test/favorites?page=1";
        save(pendingIdentity, url, 100, response(908, "pending"));
        save(otherIdentity, url, 100, response(909, "other"));
        database.execSQL("INSERT INTO OnlineFavoriteLegacyInvalidations (identity_hash, collection_hash) "
            + "SELECT identity_hash, '*' FROM OnlineFavoritePages LIMIT 1");
        database.execSQL("CREATE TRIGGER fail_full_marker_delete BEFORE DELETE ON "
            + "OnlineFavoriteLegacyInvalidations BEGIN SELECT RAISE(ABORT, 'fixture failure'); END");
        OnlineFavoritePageStore.invalidateAccount(pendingIdentity);
        try {
            try {
                store.clearAll();
                org.junit.Assert.fail("Expected marker deletion to fail");
            } catch (android.database.SQLException expected) {
                assertEquals(1, store.stats(pendingIdentity).pageCount);
                assertEquals(1, store.stats(otherIdentity).pageCount);
            }
            OnlineFavoritePageStore.Request blocked = store.beginRequest(pendingIdentity, url);
            assertNull(store.load(blocked, 200));
            store.finishRequest(blocked);
            assertNotNull(load(otherIdentity, url));
        } finally {
            database.execSQL("DROP TRIGGER fail_full_marker_delete");
            store.clearAll();
        }
    }

    private void save(String identity, int page, long time, String response) {
        save(identity, "https://example.test/favorites?page=" + page, time, response);
    }

    private void save(String identity, String url, long time, String response) {
        OnlineFavoritePageStore.Request request = store.beginRequest(identity, url);
        assertTrue(store.save(request, response, 8, time));
        store.finishRequest(request);
    }

    private OnlineFavoritePageStore.CachedPage loadPage(String identity, int page) {
        return load(identity, "https://example.test/favorites?page=" + page);
    }

    private OnlineFavoritePageStore.CachedPage load(String identity, String url) {
        OnlineFavoritePageStore.Request request = store.beginRequest(identity, url);
        OnlineFavoritePageStore.CachedPage cached = store.load(request, System.currentTimeMillis());
        store.finishRequest(request);
        return cached;
    }

    private static boolean hasColumn(SQLiteDatabase database, String columnName) {
        try (android.database.Cursor cursor = database.rawQuery(
            "PRAGMA table_info(`" + OnlineFavoritePageStore.TABLE_NAME + "`)", null)) {
            while (cursor.moveToNext()) {
                if (columnName.equals(cursor.getString(1))) return true;
            }
        }
        return false;
    }

    private void simulateVersionThreeGrouping(String requestUrl) throws Exception {
        HttpUrl url = HttpUrl.get(requestUrl);
        HttpUrl.Builder collection = url.newBuilder().query(null);
        for (int index = 0; index < url.querySize(); index++) {
            if (!"page".equals(url.queryParameterName(index))) {
                collection.addQueryParameter(url.queryParameterName(index), url.queryParameterValue(index));
            }
        }
        byte[] digest = MessageDigest.getInstance("SHA-256")
            .digest(collection.build().toString().getBytes(StandardCharsets.UTF_8));
        StringBuilder legacyHash = new StringBuilder();
        for (byte value : digest) legacyHash.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
        try (android.database.Cursor cursor = database.rawQuery(
            "SELECT collection_hash FROM `OnlineFavoritePages` LIMIT 1", null)) {
            assertTrue(cursor.moveToFirst());
            assertFalse(legacyHash.toString().equals(cursor.getString(0)));
        }
        ContentValues grouping = new ContentValues();
        grouping.put("collection_hash", legacyHash.toString());
        assertEquals(2, database.update(OnlineFavoritePageStore.TABLE_NAME, grouping, null, null));
        database.execSQL("DROP TABLE IF EXISTS `OnlineFavoriteLegacyInvalidations`");
        database.setVersion(3);
    }

    private static String responseWithIds(String title, int... ids) {
        StringBuilder result = new StringBuilder("{\"result\":[");
        for (int index = 0; index < ids.length; index++) {
            if (index > 0) result.append(',');
            result.append("{\"id\":").append(ids[index])
                .append(",\"media_id\":\"1\",\"english_title\":\"")
                .append(title).append(index).append("\",\"thumbnail\":\"g/1.jpg\"}");
        }
        return result.append("]}").toString();
    }

    private static String response(int id, String title) {
        return "{\"result\":[{\"id\":" + id + ",\"media_id\":\"1\","
            + "\"english_title\":\"" + title + "\",\"thumbnail\":\"g/1.jpg\"}]}";
    }

    private static String repeat(char value, int count) {
        StringBuilder result = new StringBuilder(count);
        for (int index = 0; index < count; index++) result.append(value);
        return result.toString();
    }
}
