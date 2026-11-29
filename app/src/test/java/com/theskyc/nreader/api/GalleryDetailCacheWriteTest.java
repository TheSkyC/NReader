package com.theskyc.nreader.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;
import android.os.Parcel;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.GalleryDetailCacheStore;
import com.theskyc.nreader.components.cache.CacheDirectories;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.Utility;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class GalleryDetailCacheWriteTest {
    private static final String DETAIL = "{\"id\":117,\"media_id\":1,\"num_pages\":1,"
        + "\"title\":{\"pretty\":\"Test\"},\"cover\":{\"path\":\"galleries/1/cover.png\"},"
        + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
        + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}],"
        + "\"tags\":[],\"is_favorited\":true,\"comments\":[\"private\"]}";

    private Application app;
    private DatabaseHelper database;
    private OkHttpClient previousClient;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        app.deleteDatabase("Entries.db");
        database = new DatabaseHelper(app);
        database.getWritableDatabase();
        Global.initFromShared(app);
        previousClient = Global.client;
        AuthStore.clear(app);
        try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(app)) {
            store.clearAll(GalleryDetailCacheStore.markClearPending());
        }
    }

    @After public void tearDown() {
        AuthStore.clear(app);
        Global.client = previousClient;
        database.close();
    }

    @Test public void savesOnlySanitizedDetailsForTheCurrentAccountAndKeepsThemAfterFailure() throws Exception {
        AuthStore.saveApiKey(app, "account-a-test-key", true);
        String accountA = AuthStore.activeIdentity(app);
        assertNotNull(accountA);
        GalleryDetailCacheStore.CacheMetrics initialMetrics = cacheMetrics();
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            boolean success = calls.getAndIncrement() == 0;
            return response(chain.request(), success ? 200 : 503, success ? DETAIL : "{}");
        }).build();
        Result first = request();
        assertTrue(first.success);
        assertEquals(1, first.cache.getCount());
        GalleryDetailCacheStore.CacheMetrics afterSuccess = cacheMetrics();
        assertEquals(initialMetrics.cacheMisses + 1, afterSuccess.cacheMisses);
        assertEquals(initialMetrics.refreshSuccesses + 1, afterSuccess.refreshSuccesses);
        GalleryDetailCacheStore.CachedDetail saved = cached(accountA);
        assertNotNull(saved);
        assertFalse(saved.payload.contains("private"));
        assertFalse(saved.payload.contains("is_favorited"));
        assertNull(cached(null));

        Result failed = request();
        assertFalse(failed.success);
        assertNotNull(failed.error);
        assertEquals(0, failed.cache.getCount());
        GalleryDetailCacheStore.CacheMetrics afterFailure = cacheMetrics();
        assertEquals(afterSuccess.cacheHits + 1, afterFailure.cacheHits);
        assertEquals(afterSuccess.refreshFailures + 1, afterFailure.refreshFailures);
        assertEquals(afterSuccess.cachedFallbacks + 1, afterFailure.cachedFallbacks);
        assertEquals(saved.payload, cached(accountA).payload);
        AuthStore.saveApiKey(app, "account-b-test-key", true);
        assertNull(cached(AuthStore.activeIdentity(app)));
        AuthStore.saveApiKey(app, "account-a-test-key", true);
        assertEquals(saved.payload, cached(AuthStore.activeIdentity(app)).payload);
    }

    @Test public void clearingDuringNetworkRequestPreventsLateCacheWrite() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Timed out");
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException(error);
            }
            return response(chain.request(), 200, DETAIL);
        }).build();
        Result result = new Result();
        GalleryDetailRequests.open(app, 117, result);
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(app)) {
                store.clearAll(GalleryDetailCacheStore.markClearPending());
            }
        } finally {
            release.countDown();
        }
        assertTrue(result.end.await(5, TimeUnit.SECONDS));
        assertTrue(result.success);
        assertNull(cached(null));
    }

    @Test public void unavailableIdentityDoesNotPopulateGuestCache() throws Exception {
        AuthStore.saveApiKey(app, "rejected-test-key", false);
        assertNull(AuthStore.activeIdentity(app));
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> response(chain.request(), 200, DETAIL)).build();
        assertTrue(request().success);
        assertNull(cached(null));
    }

    @Test public void unsupportedImagePathsDoNotPreventOnlineLoading() throws Exception {
        String unsupported = DETAIL.replace("galleries/1/1.png", "another-layout/1.png");
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> response(chain.request(), 200, unsupported)).build();
        assertTrue(request().success);
        assertNull(cached(null));
    }

    @Test public void unavailableCacheDoesNotPreventOnlineLoading() throws Exception {
        File databaseFile = new File(CacheDirectories.galleryDetailCache(app), "details.db");
        SQLiteDatabase.deleteDatabase(databaseFile);
        assertTrue(databaseFile.mkdir());
        try {
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> response(chain.request(), 200, DETAIL)).build();
            assertTrue(request().success);
        } finally {
            assertTrue(databaseFile.delete());
        }
    }

    @Test public void cachedDetailArrivesBeforeRefreshAndSurvivesRefreshFailure() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            if (calls.getAndIncrement() == 0) return response(chain.request(), 200, DETAIL);
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Timed out");
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException(error);
            }
            return response(chain.request(), 503, "{}");
        }).build();
        assertTrue(request().success);
        Result refresh = new Result();
        GalleryDetailRequests.open(app, 117, refresh);
        try {
            assertTrue(refresh.cache.await(5, TimeUnit.SECONDS));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertNotNull(refresh.cachedGallery);
            assertEquals(117, refresh.cachedGallery.getId());
            assertNull(refresh.cachedGallery.isOnlineFavorite());
            assertFalse(refresh.success);
        } finally {
            release.countDown();
        }
        assertTrue(refresh.end.await(5, TimeUnit.SECONDS));
        assertNotNull(refresh.error);
        assertNotNull(cached(null));
        assertEquals(1, cacheMetrics().cachedFallbacks);
    }

    @Test public void clearInvalidatesCacheAlreadyQueuedForAnotherSubscriber() throws Exception {
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> response(chain.request(), 200, DETAIL)).build();
        assertTrue(request().success);
        CountDownLatch networkEntered = new CountDownLatch(1), releaseNetwork = new CountDownLatch(1);
        CountDownLatch firstCache = new CountDownLatch(1), releaseFirst = new CountDownLatch(1);
        AtomicBoolean firstValidAfterClear = new AtomicBoolean(true);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            networkEntered.countDown();
            try {
                if (!releaseNetwork.await(5, TimeUnit.SECONDS)) throw new IOException("Timed out");
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException(error);
            }
            return response(chain.request(), 503, "{}");
        }).build();
        GalleryDetailRequests.Callback first = new GalleryDetailRequests.Callback() {
            @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt,
                                             java.util.function.BooleanSupplier valid) {
                firstCache.countDown();
                try {
                    if (!releaseFirst.await(5, TimeUnit.SECONDS)) return;
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    return;
                }
                firstValidAfterClear.set(valid.getAsBoolean());
            }
            @Override public void onSuccess(List<GenericGallery> galleries) { }
            @Override public void onRelated(List<SimpleGallery> related) { }
            @Override public void onFailure(Exception error) { }
            @Override public void onEnd() { }
        };
        Result second = new Result();
        GalleryDetailRequests.open(app, 117, first);
        try {
            assertTrue(firstCache.await(5, TimeUnit.SECONDS));
            assertTrue(networkEntered.await(5, TimeUnit.SECONDS));
            GalleryDetailRequests.open(app, 117, second);
            try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(app)) {
                store.clearAll(GalleryDetailCacheStore.markClearPending());
            }
        } finally {
            releaseFirst.countDown();
            releaseNetwork.countDown();
        }
        assertTrue(second.end.await(5, TimeUnit.SECONDS));
        assertFalse(firstValidAfterClear.get());
        assertEquals(1, second.cache.getCount());
        assertNull(cached(null));
    }

    @Test public void unreadableCacheSnapshotDoesNotBlockNetworkResult() throws Exception {
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> response(chain.request(), 200, DETAIL)).build();
        assertTrue(request().success);
        CountDownLatch firstCache = new CountDownLatch(1), releaseFirst = new CountDownLatch(1);
        CountDownLatch networkEntered = new CountDownLatch(1), releaseNetwork = new CountDownLatch(1);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            networkEntered.countDown();
            try {
                if (!releaseNetwork.await(5, TimeUnit.SECONDS)) throw new IOException("Timed out");
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException(error);
            }
            return response(chain.request(), 200, DETAIL);
        }).build();
        GalleryDetailRequests.Callback first = new GalleryDetailRequests.Callback() {
            @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt,
                                             java.util.function.BooleanSupplier valid) {
                firstCache.countDown();
                try {
                    releaseFirst.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                }
            }
            @Override public void onSuccess(List<GenericGallery> galleries) { }
            @Override public void onRelated(List<SimpleGallery> related) { }
            @Override public void onFailure(Exception error) { }
            @Override public void onEnd() { }
        };
        GalleryDetailRequests.Subscription subscription = GalleryDetailRequests.open(app, 117, first);
        Result second = new Result();
        try {
            assertTrue(firstCache.await(5, TimeUnit.SECONDS));
            assertTrue(networkEntered.await(5, TimeUnit.SECONDS));
            Object entry = ReflectionHelpers.getField(subscription, "entry");
            Parcel parcel = Parcel.obtain();
            byte[] brokenSnapshot;
            try {
                parcel.writeInt(1);
                parcel.writeInt(1000);
                brokenSnapshot = parcel.marshall();
            } finally {
                parcel.recycle();
            }
            ReflectionHelpers.setField(entry, "cache", brokenSnapshot);
            GalleryDetailRequests.open(app, 117, second);
        } finally {
            releaseFirst.countDown();
            releaseNetwork.countDown();
        }
        assertTrue(second.end.await(5, TimeUnit.SECONDS));
        assertTrue(second.success);
        assertNull(second.error);
    }

    private Result request() throws Exception {
        Result result = new Result();
        GalleryDetailRequests.open(app, 117, result);
        assertTrue(result.end.await(5, TimeUnit.SECONDS));
        return result;
    }

    private GalleryDetailCacheStore.CachedDetail cached(String identity) {
        GalleryDetailCacheStore.Request request = GalleryDetailCacheStore.beginRequest(Utility.getBaseUrl(), identity, 117);
        try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(app)) {
            return store.load(request, System.currentTimeMillis());
        } finally {
            GalleryDetailCacheStore.finishRequest(request);
        }
    }

    private GalleryDetailCacheStore.CacheMetrics cacheMetrics() {
        try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(app)) {
            return store.cacheMetrics();
        }
    }

    private static Response response(okhttp3.Request request, int code, String body) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
            .message(code == 200 ? "OK" : "Unavailable").body(ResponseBody.create(body, null)).build();
    }

    private static final class Result implements GalleryDetailRequests.Callback {
        final CountDownLatch end = new CountDownLatch(1);
        final CountDownLatch cache = new CountDownLatch(1);
        volatile boolean success;
        volatile Exception error;
        volatile Gallery cachedGallery;

        @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt,
                                          java.util.function.BooleanSupplier valid) {
            if (valid.getAsBoolean()) {
                cachedGallery = (Gallery) galleries.get(0);
                cache.countDown();
            }
        }
        @Override public void onSuccess(List<GenericGallery> galleries) { success = true; }
        @Override public void onRelated(List<SimpleGallery> related) { }
        @Override public void onFailure(Exception error) { this.error = error; }
        @Override public void onEnd() { end.countDown(); }
    }
}
