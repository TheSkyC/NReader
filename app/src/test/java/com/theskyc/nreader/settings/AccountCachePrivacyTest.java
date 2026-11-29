package com.theskyc.nreader.settings;

import android.app.Application;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import com.theskyc.nreader.R;
import com.theskyc.nreader.async.database.GalleryDetailCacheStore;
import com.theskyc.nreader.async.database.OnlineFavoritePageStore;
import com.theskyc.nreader.async.database.SearchPageStore;
import com.theskyc.nreader.components.cache.CacheDirectories;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class AccountCachePrivacyTest {
    @Test public void sharedIdentityRemainsCachedWhenItsCurrentAccountIsLeft() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        String setting = app.getString(R.string.preference_key_clear_departed_account_cache);
        app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().putBoolean(setting, false).commit();
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        SecretKey secret = generator.generateKey();
        AccountVault vault = new AccountVault(new File(app.getNoBackupFilesDir(), "privacy-shared-vault"), () -> secret);
        AccountRepository repository = new AccountRepository(vault,
            (previous, clearCurrent) -> AccountCachePrivacy.beforeDeparture(app, previous, clearCurrent));
        String firstKey = "privacy-shared-first";
        String secondKey = "privacy-shared-second";
        String firstId = ApiAuthInterceptor.fingerprint(firstKey);
        String secondId = ApiAuthInterceptor.fingerprint(secondKey);
        AccountVault.Account first = new AccountVault.Account(firstId, AccountVault.Type.API_KEY,
            "fixture", null, firstKey, null, null, 0, 0, false, 42);
        AccountVault.Account second = new AccountVault.Account(secondId, AccountVault.Type.API_KEY,
            "fixture", null, secondKey, null, null, 0, 0, false, 42);
        SearchPageStore search = SearchPageStore.open(app);
        try {
            repository.open();
            repository.putAndSelect(first, repository.identityGeneration());
            repository.putApiKeyAndSelect(second, first.id, repository.identityGeneration());
            repository.putAndSelect(first, repository.identityGeneration());
            String url = "https://example.test/search?page=1";
            SearchPageStore.Request before = search.beginRequest(firstId, url);
            assertTrue(search.save(before, "{\"result\":[{\"id\":123}]}", 1, 100));
            app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().putBoolean(setting, true).commit();
            repository.select(second.id);
            SearchPageStore.Request after = search.beginRequest(firstId, url);
            assertNotNull(search.load(after, 101));
            assertEquals(java.util.Collections.singletonList(firstId), repository.account(secondId).retiredCacheIdentities);
            search.finishRequest(before);
            search.finishRequest(after);
        } finally {
            search.close();
            app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().remove(setting).commit();
        }
    }

    @Test public void rotatingInactiveKeyPreservesItsPartitionUntilDeparture() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        String setting = app.getString(R.string.preference_key_clear_departed_account_cache);
        app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().putBoolean(setting, true).commit();
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        SecretKey secret = generator.generateKey();
        AccountVault vault = new AccountVault(new File(app.getNoBackupFilesDir(), "privacy-inactive-rotation-vault"), () -> secret);
        AccountRepository repository = new AccountRepository(vault,
            (previous, clearCurrent) -> AccountCachePrivacy.beforeDeparture(app, previous, clearCurrent));
        String oldKey = "privacy-inactive-old";
        String newKey = "privacy-inactive-new";
        String oldIdentity = ApiAuthInterceptor.fingerprint(oldKey);
        String newIdentity = ApiAuthInterceptor.fingerprint(newKey);
        AccountVault.Account oldAccount = new AccountVault.Account(oldIdentity, AccountVault.Type.API_KEY,
            "fixture", null, oldKey, null, null, 0, 0, false, 42);
        AccountVault.Account newAccount = new AccountVault.Account(newIdentity, AccountVault.Type.API_KEY,
            "fixture", null, newKey, null, null, 0, 0, false, 42);
        AccountVault.Account active = new AccountVault.Account("privacy-inactive-other", AccountVault.Type.PASSWORD,
            "other", null, null, null, "refresh", 0, 1, false, 7);
        SearchPageStore search = SearchPageStore.open(app);
        try {
            repository.open();
            repository.putAndSelect(oldAccount, repository.identityGeneration());
            repository.putAndSelect(active, repository.identityGeneration());
            String url = "https://example.test/search?page=1";
            String payload = "{\"result\":[{\"id\":123}]}";
            SearchPageStore.Request old = search.beginRequest(oldIdentity, url);
            SearchPageStore.Request current = search.beginRequest(active.id, url);
            assertTrue(search.save(old, payload, 1, 100));
            assertTrue(search.save(current, payload, 1, 100));
            assertTrue(repository.putApiKeyAndSelect(newAccount, oldIdentity, repository.identityGeneration()));
            assertTrue(search.save(old, payload, 1, 101));
            assertFalse(search.save(current, payload, 1, 101));
            SearchPageStore.Request rereadOld = search.beginRequest(oldIdentity, url);
            SearchPageStore.Request rereadCurrent = search.beginRequest(active.id, url);
            assertNotNull(search.load(rereadOld, 102));
            assertNull(search.load(rereadCurrent, 102));
            AccountRepository reopened = new AccountRepository(vault,
                (previous, clearCurrent) -> AccountCachePrivacy.beforeDeparture(app, previous, clearCurrent));
            reopened.open();
            reopened.select(active.id);
            SearchPageStore.Request afterDeparture = search.beginRequest(oldIdentity, url);
            assertNull(search.load(afterDeparture, 103));
            search.finishRequest(afterDeparture);
            search.finishRequest(old);
            search.finishRequest(current);
            search.finishRequest(rereadOld);
            search.finishRequest(rereadCurrent);
        } finally {
            search.close();
            app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().remove(setting).commit();
        }
    }

    @Test public void rotatingActiveKeyPreservesOldPartitionUntilDeparture() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        String setting = app.getString(R.string.preference_key_clear_departed_account_cache);
        app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().putBoolean(setting, true).commit();
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        SecretKey secret = generator.generateKey();
        AccountVault vault = new AccountVault(new File(app.getNoBackupFilesDir(), "privacy-rotation-vault"), () -> secret);
        AccountRepository repository = new AccountRepository(vault,
            (previous, clearCurrent) -> AccountCachePrivacy.beforeDeparture(app, previous, clearCurrent));
        String oldKey = "privacy-rotation-old";
        String newKey = "privacy-rotation-new";
        String oldIdentity = ApiAuthInterceptor.fingerprint(oldKey);
        String newIdentity = ApiAuthInterceptor.fingerprint(newKey);
        AccountVault.Account oldAccount = new AccountVault.Account(oldIdentity, AccountVault.Type.API_KEY,
            "fixture", null, oldKey, null, null, 0, 0, false, 42);
        AccountVault.Account newAccount = new AccountVault.Account(newIdentity, AccountVault.Type.API_KEY,
            "fixture", null, newKey, null, null, 0, 0, false, 42);
        SearchPageStore search = SearchPageStore.open(app);
        try {
            repository.open();
            repository.putAndSelect(oldAccount, repository.identityGeneration());
            String url = "https://example.test/search?page=1";
            SearchPageStore.Request old = search.beginRequest(oldIdentity, url);
            assertTrue(search.save(old, "{\"result\":[{\"id\":123}]}", 1, 100));
            assertTrue(repository.putApiKeyAndSelect(newAccount, oldIdentity, repository.identityGeneration()));
            assertTrue(search.save(old, "{\"result\":[{\"id\":123}]}", 1, 101));
            SearchPageStore.Request reread = search.beginRequest(oldIdentity, url);
            assertNotNull(search.load(reread, 102));
            search.finishRequest(old);
            search.finishRequest(reread);
            AccountRepository reopened = new AccountRepository(vault,
                (previous, clearCurrent) -> AccountCachePrivacy.beforeDeparture(app, previous, clearCurrent));
            reopened.open();
            assertEquals(newIdentity, reopened.snapshot().activeId);
            reopened.select(null);
            SearchPageStore.Request afterDeparture = search.beginRequest(oldIdentity, url);
            assertNull(search.load(afterDeparture, 103));
            search.finishRequest(afterDeparture);
        } finally {
            search.close();
            app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().remove(setting).commit();
        }
    }

    @Test public void switchingBackDoesNotClearTheAccountBeingEntered() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        String key = app.getString(R.string.preference_key_clear_departed_account_cache);
        app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().putBoolean(key, true).commit();
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        SecretKey secret = generator.generateKey();
        AccountVault vault = new AccountVault(new File(app.getNoBackupFilesDir(), "privacy-switch-vault"), () -> secret);
        AccountRepository repository = new AccountRepository(vault,
            (previous, clearCurrent) -> AccountCachePrivacy.beforeDeparture(app, previous, clearCurrent));
        AccountVault.Account first = new AccountVault.Account("privacy-switch-a", AccountVault.Type.PASSWORD,
            "first", null, null, null, "refresh", 0, 1, false, 1);
        AccountVault.Account second = new AccountVault.Account("privacy-switch-b", AccountVault.Type.PASSWORD,
            "second", null, null, null, "refresh", 0, 1, false, 2);
        repository.open();
        repository.putAndSelect(first, repository.identityGeneration());
        repository.putAccount(second, repository.identityGeneration(), false);
        SearchPageStore search = SearchPageStore.open(app);
        try {
            String url = "https://example.test/search?page=1";
            String page = "{\"result\":[{\"id\":124}]}";
            SearchPageStore.Request old = search.beginRequest(first.id, url);
            assertTrue(search.save(old, page, 1, 100));
            repository.select(second.id);
            assertFalse(search.save(old, page, 1, 101));
            SearchPageStore.Request fresh = search.beginRequest(first.id, url);
            assertTrue(search.save(fresh, page, 1, 102));
            repository.select(first.id);
            assertNotNull(search.load(fresh, 103));
            search.finishRequest(old);
            search.finishRequest(fresh);
        } finally {
            search.close();
            app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().remove(key).commit();
        }
    }

    @Test public void failedCleanupKeepsAccountSelectedAndAllowsRetry() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        String key = app.getString(R.string.preference_key_clear_departed_account_cache);
        app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().putBoolean(key, true).commit();
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        SecretKey secret = generator.generateKey();
        AccountVault vault = new AccountVault(new File(app.getNoBackupFilesDir(), "privacy-test-vault"), () -> secret);
        AccountRepository repository = new AccountRepository(vault,
            (previous, clearCurrent) -> AccountCachePrivacy.beforeDeparture(app, previous, clearCurrent));
        String identity = "privacy-failure-account";
        AccountVault.Account first = new AccountVault.Account(identity, AccountVault.Type.PASSWORD,
            "first", null, null, null, "refresh", 0, 1, false, 1);
        AccountVault.Account second = new AccountVault.Account("privacy-next-account", AccountVault.Type.PASSWORD,
            "second", null, null, null, "refresh", 0, 1, false, 2);
        repository.open();
        repository.putAndSelect(first, repository.identityGeneration());
        repository.putAccount(second, repository.identityGeneration(), false);
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(app);
        OnlineFavoritePageStore.Request request = store.beginRequest(identity, "https://example.test/favorites?page=1");
        assertTrue(store.save(request, "{\"result\":[{\"id\":123}]}", 1, 100));
        store.finishRequest(request);
        store.close();
        File path = new File(CacheDirectories.favoritePageCache(app), "pages.db");
        SQLiteDatabase database = SQLiteDatabase.openDatabase(path.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
        try {
            database.execSQL("CREATE TRIGGER fail_privacy_clear BEFORE DELETE ON `OnlineFavoritePages` "
                + "BEGIN SELECT RAISE(ABORT, 'fixture'); END");
            try {
                repository.select(second.id);
                fail("Cleanup failure must prevent account switching");
            } catch (AccountRuntime.CacheCleanupException expected) {
                assertEquals(first.id, repository.snapshot().activeId);
                assertEquals(first.id, vault.load().activeId);
            }
            database.execSQL("DROP TRIGGER fail_privacy_clear");
            repository.select(second.id);
            assertEquals(second.id, repository.snapshot().activeId);
        } finally {
            database.close();
            app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().remove(key).commit();
        }
    }

    @Test public void optInClearsOnlyDepartedAccountPartitions() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        String key = app.getString(R.string.preference_key_clear_departed_account_cache);
        app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().remove(key).commit();
        String identity = "privacy-test-account-a";
        String other = "privacy-test-account-b";
        String url = "https://example.test/favorites?page=1";
        String searchUrl = "https://example.test/search?page=1";
        String page = "{\"result\":[{\"id\":123,\"media_id\":\"1\",\"english_title\":\"test\"}]}";
        String detailJson = "{\"id\":123,\"media_id\":42,\"num_pages\":1,"
            + "\"title\":{\"pretty\":\"test\"},\"cover\":{\"path\":\"galleries/42/cover.jpg\"},"
            + "\"thumbnail\":{\"path\":\"galleries/42/thumb.jpg\"},"
            + "\"pages\":[{\"path\":\"galleries/42/1.jpg\"}],\"tags\":[]}";
        AccountVault.Account account = new AccountVault.Account(identity, AccountVault.Type.PASSWORD,
            "fixture", null, null, null, "refresh", 0, 1, false, 1);
        try (GalleryDetailCacheStore details = GalleryDetailCacheStore.open(app)) {
            OnlineFavoritePageStore favorites = OnlineFavoritePageStore.open(app);
            SearchPageStore search = SearchPageStore.open(app);
            try {
                favorites.clearAll();
                search.clearAll();
                OnlineFavoritePageStore.Request favoriteA = favorites.beginRequest(identity, url);
                OnlineFavoritePageStore.Request favoriteB = favorites.beginRequest(other, url);
                SearchPageStore.Request searchA = search.beginRequest(identity, searchUrl);
                SearchPageStore.Request searchB = search.beginRequest(other, searchUrl);
                GalleryDetailCacheStore.Request detailA = GalleryDetailCacheStore.beginRequest("source", identity, 123);
                GalleryDetailCacheStore.Request detailB = GalleryDetailCacheStore.beginRequest("source", other, 123);
                assertTrue(favorites.save(favoriteA, page, 1, 100));
                assertTrue(favorites.save(favoriteB, page, 1, 100));
                assertTrue(search.save(searchA, page, 1, 100));
                assertTrue(search.save(searchB, page, 1, 100));
                assertTrue(details.save(detailA, detailJson, 100));
                assertTrue(details.save(detailB, detailJson, 100));
                app.getSharedPreferences("online_favorite_cache", Context.MODE_PRIVATE).edit()
                    .putString("identity", identity).putString("states", "{\"123\":true}").commit();
                AccountCachePrivacy.beforeDeparture(app, account, true);
                assertNotNull(favorites.load(favoriteA, 101));
                assertNotNull(search.load(searchA, 101));
                assertNotNull(details.load(detailA, 101));
                app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().putBoolean(key, true).commit();
                AccountCachePrivacy.beforeDeparture(app, account, true);
                assertFalse(favorites.save(favoriteA, page, 1, 102));
                assertFalse(search.save(searchA, page, 1, 102));
                assertFalse(details.save(detailA, detailJson, 102));
                assertNull(app.getSharedPreferences("online_favorite_cache", Context.MODE_PRIVATE)
                    .getString("identity", null));
                assertNotNull(favorites.load(favoriteB, 102));
                assertNotNull(search.load(searchB, 102));
                assertNotNull(details.load(detailB, 102));
                OnlineFavoritePageStore.Request rereadFavorite = favorites.beginRequest(identity, url);
                SearchPageStore.Request rereadSearch = search.beginRequest(identity, searchUrl);
                GalleryDetailCacheStore.Request rereadDetail = GalleryDetailCacheStore.beginRequest("source", identity, 123);
                assertNull(favorites.load(rereadFavorite, 103));
                assertNull(search.load(rereadSearch, 103));
                assertNull(details.load(rereadDetail, 103));
                favorites.finishRequest(rereadFavorite);
                search.finishRequest(rereadSearch);
                GalleryDetailCacheStore.finishRequest(rereadDetail);
                favorites.finishRequest(favoriteA);
                favorites.finishRequest(favoriteB);
                search.finishRequest(searchA);
                search.finishRequest(searchB);
                GalleryDetailCacheStore.finishRequest(detailA);
                GalleryDetailCacheStore.finishRequest(detailB);
            } finally {
                favorites.close();
                search.close();
            }
        } finally {
            app.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().remove(key).commit();
        }
    }
}
