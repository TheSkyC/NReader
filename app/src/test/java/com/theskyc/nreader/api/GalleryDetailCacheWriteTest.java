package com.theskyc.nreader.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;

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

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            boolean success = calls.getAndIncrement() == 0;
            return response(chain.request(), success ? 200 : 503, success ? DETAIL : "{}");
        }).build();
        Result first = request();
        assertTrue(first.success);
        GalleryDetailCacheStore.CachedDetail saved = cached(accountA);
        assertNotNull(saved);
        assertFalse(saved.payload.contains("private"));
        assertFalse(saved.payload.contains("is_favorited"));
        assertNull(cached(null));

        Result failed = request();
        assertFalse(failed.success);
        assertNotNull(failed.error);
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

    private static Response response(okhttp3.Request request, int code, String body) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
            .message(code == 200 ? "OK" : "Unavailable").body(ResponseBody.create(body, null)).build();
    }

    private static final class Result implements GalleryDetailRequests.Callback {
        final CountDownLatch end = new CountDownLatch(1);
        volatile boolean success;
        volatile Exception error;

        @Override public void onSuccess(List<GenericGallery> galleries) { success = true; }
        @Override public void onRelated(List<SimpleGallery> related) { }
        @Override public void onFailure(Exception error) { this.error = error; }
        @Override public void onEnd() { end.countDown(); }
    }
}
