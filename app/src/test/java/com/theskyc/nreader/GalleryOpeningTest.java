// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;
import android.content.ContentValues;
import android.os.Looper;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.view.menu.MenuBuilder;
import androidx.appcompat.widget.Toolbar;
import com.bumptech.glide.request.target.DrawableImageViewTarget;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.progressindicator.IndeterminateDrawable;
import com.google.android.material.tabs.TabLayout;

import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.adapters.FavoriteAdapter;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.GalleryDetailCacheStore;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.GalleryOpenGate;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.utility.Utility;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.json.JSONObject;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class GalleryOpeningTest {
    private static final String DETAIL = "{\"id\":117,\"media_id\":1,\"num_pages\":1,"
        + "\"title\":{\"pretty\":\"Test\"},\"cover\":{\"path\":\"galleries/1/cover.png\"},"
        + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
        + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}";

    @Test
    public void localGalleryCoverIsNotRestartedOnNetworkRecovery() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        ReflectionHelpers.setStaticField(Global.class, "usageWifi", Global.DataUsageType.FULL);
        com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType previous =
            com.theskyc.nreader.utility.network.NetworkUtil.getType();
        com.theskyc.nreader.utility.network.NetworkUtil.setType(
            com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            File folder = new File(application.getCacheDir(), "local-cover-recovery-test");
            assertTrue(folder.isDirectory() || folder.mkdirs());
            File page = new File(folder, "1.jpg");
            assertTrue(page.isFile() || page.createNewFile());
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new LocalGallery(folder, true));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                android.widget.ImageView cover = activity.findViewById(R.id.gallery_cover);
                DrawableImageViewTarget target = new DrawableImageViewTarget(cover);
                com.bumptech.glide.Glide.with(activity).clear(target);
                AtomicInteger clears = new AtomicInteger();
                com.bumptech.glide.request.Request original = (com.bumptech.glide.request.Request)
                    java.lang.reflect.Proxy.newProxyInstance(com.bumptech.glide.request.Request.class.getClassLoader(),
                        new Class<?>[]{com.bumptech.glide.request.Request.class}, (proxy, method, arguments) -> {
                            if (method.getName().equals("clear")) { clears.incrementAndGet(); return null; }
                            if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                            if (method.getName().equals("equals")) return proxy == arguments[0];
                            if (method.getReturnType() == boolean.class) return false;
                            return null;
                        });
                target.setRequest(original);
                com.theskyc.nreader.utility.network.NetworkUtil.setType(
                    com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(0, clears.get());
                assertTrue(target.getRequest() == original);
                target.setRequest(null);
            }
        } finally {
            Global.initFromShared(application);
            com.theskyc.nreader.utility.network.NetworkUtil.setType(previous);
        }
    }

    @Test
    public void requestedPageDoesNotOpenAgainAfterActivityRecreation() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new Gallery(application, DETAIL, null, false));
            intent.putExtra(application.getPackageName() + ".ZOOM", 1);
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                assertTrue(Shadows.shadowOf(controller.get()).getNextStartedActivity() != null);
                controller.recreate();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(Shadows.shadowOf(controller.get()).getNextStartedActivity() == null);
            }
        }
    }

    @Test
    public void requestedPageOpensFromRecentDetailCacheWhenImageNetworkIsDisabled() throws Exception {
        assertRequestedPageOpensFromRecentDetailCache(false, false);
    }

    @Test
    public void requestedPageOpensFromRecentDetailCacheWhenImageNetworkIsAllowed() throws Exception {
        assertRequestedPageOpensFromRecentDetailCache(true, false);
    }

    @Test
    public void requestedPageOutsideCachedManifestWaitsForOnlineDetails() throws Exception {
        assertRequestedPageOpensFromRecentDetailCache(true, true);
    }

    private void assertRequestedPageOpensFromRecentDetailCache(boolean networkAllowed, boolean outsideCache)
        throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        OkHttpClient previousClient = Global.client;
        com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType previousNetwork =
            com.theskyc.nreader.utility.network.NetworkUtil.getType();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            AuthStore.clear(application);
            if (networkAllowed) ReflectionHelpers.setStaticField(Global.class, "usageWifi", Global.DataUsageType.FULL);
            com.theskyc.nreader.utility.network.NetworkUtil.setType(
                networkAllowed ? com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI
                    : com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
            String payload = DETAIL.substring(0, DETAIL.length() - 1) + ",\"tags\":[]}";
            GalleryDetailCacheStore.Request cacheRequest = GalleryDetailCacheStore.beginRequest(Utility.getBaseUrl(), null, 117);
            try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(application)) {
                assertTrue(store.save(cacheRequest, payload, System.currentTimeMillis()));
            } finally {
                GalleryDetailCacheStore.finishRequest(cacheRequest);
            }
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                String updated = payload.replace("\"num_pages\":1", "\"num_pages\":2")
                    .replace("\"width\":1,\"height\":1}]", "\"width\":1,\"height\":1},"
                        + "{\"path\":\"galleries/1/2.png\",\"width\":1,\"height\":1}]");
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(outsideCache ? 200 : 503).message(outsideCache ? "OK" : "offline")
                    .body(ResponseBody.create(outsideCache ? updated : "{}", null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY",
                new SimpleGallery(new Gallery(application, DETAIL, null, false)));
            intent.putExtra(application.getPackageName() + ".ZOOM", outsideCache ? 2 : 1);
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                if (outsideCache) {
                    long cacheDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
                    while (System.nanoTime() < cacheDeadline) {
                        Shadows.shadowOf(Looper.getMainLooper()).idle();
                        assertTrue(Shadows.shadowOf(activity).getNextStartedActivity() == null);
                        Thread.sleep(10);
                    }
                    release.countDown();
                }
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                Intent opened = null;
                while (opened == null && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    opened = Shadows.shadowOf(activity).getNextStartedActivity();
                    if (opened == null) Thread.sleep(10);
                }
                assertTrue(opened != null);
                assertEquals(ZoomActivity.class.getName(), opened.getComponent().getClassName());
                assertEquals(outsideCache ? 2 : 1, opened.getIntExtra(application.getPackageName() + ".PAGE", 0));
                release.countDown();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(Shadows.shadowOf(activity).getNextStartedActivity() == null);
            }
        } finally {
            release.countDown();
            AuthStore.clear(application);
            Global.client = previousClient;
            Global.initFromShared(application);
            com.theskyc.nreader.utility.network.NetworkUtil.setType(previousNetwork);
        }
    }

    @Test
    public void detailCoverRetriesOnlyWhileStartedAndNetworkIsAllowed() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        ReflectionHelpers.setStaticField(Global.class, "usageWifi", Global.DataUsageType.FULL);
        ReflectionHelpers.setStaticField(Global.class, "usageMobile", Global.DataUsageType.NONE);
        com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType previous =
            com.theskyc.nreader.utility.network.NetworkUtil.getType();
        com.theskyc.nreader.utility.network.NetworkUtil.setType(
            com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new Gallery(application, DETAIL, null, false));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                View cover = activity.findViewById(R.id.gallery_cover);
                Object original = cover.getTag();
                assertTrue(original != null);
                com.theskyc.nreader.utility.network.NetworkUtil.setType(
                    com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.METERED);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(original == cover.getTag());
                com.theskyc.nreader.utility.network.NetworkUtil.setType(
                    com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Object retried = cover.getTag();
                assertTrue(original != retried && retried != null);
                controller.pause().stop();
                com.theskyc.nreader.utility.network.NetworkUtil.setType(
                    com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
                com.theskyc.nreader.utility.network.NetworkUtil.setType(
                    com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(retried == cover.getTag());
            }
        } finally {
            Global.initFromShared(application);
            com.theskyc.nreader.utility.network.NetworkUtil.setType(previous);
        }
    }

    @Test
    public void completedPageThumbnailIsNotRestartedOnNetworkRecovery() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        ReflectionHelpers.setStaticField(Global.class, "usageWifi", Global.DataUsageType.FULL);
        com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType previous =
            com.theskyc.nreader.utility.network.NetworkUtil.getType();
        com.theskyc.nreader.utility.network.NetworkUtil.setType(
            com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new Gallery(application, DETAIL, null, false));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                androidx.recyclerview.widget.RecyclerView originalRecycler = activity.findViewById(R.id.recycler);
                com.theskyc.nreader.adapters.GalleryAdapter adapter = ReflectionHelpers.getField(activity, "adapter");
                originalRecycler.setAdapter(null);
                androidx.recyclerview.widget.RecyclerView recycler = new androidx.recyclerview.widget.RecyclerView(activity);
                recycler.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(activity));
                recycler.setAdapter(adapter);
                recycler.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY));
                recycler.layout(0, 0, 600, 1000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                androidx.recyclerview.widget.RecyclerView.ViewHolder holder = recycler.findViewHolderForAdapterPosition(1);
                assertTrue(holder != null);
                android.widget.ImageView image = holder.itemView.findViewById(R.id.image);
                DrawableImageViewTarget target = new DrawableImageViewTarget(image);
                com.bumptech.glide.Glide.with(activity).clear(target);
                AtomicInteger clears = new AtomicInteger();
                com.bumptech.glide.request.Request completed = (com.bumptech.glide.request.Request)
                    java.lang.reflect.Proxy.newProxyInstance(com.bumptech.glide.request.Request.class.getClassLoader(),
                        new Class<?>[]{com.bumptech.glide.request.Request.class}, (proxy, method, arguments) -> {
                            if (method.getName().equals("clear")) { clears.incrementAndGet(); return null; }
                            if (method.getName().equals("isComplete")) return true;
                            if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                            if (method.getName().equals("equals")) return proxy == arguments[0];
                            if (method.getReturnType() == boolean.class) return false;
                            return null;
                        });
                target.setRequest(completed);
                com.theskyc.nreader.utility.network.NetworkUtil.setType(
                    com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                adapter.reloadAttachedImages(recycler);
                assertTrue(target.getRequest() == completed);
                assertEquals(0, clears.get());
                target.setRequest(null);
            }
        } finally {
            Global.initFromShared(application);
            com.theskyc.nreader.utility.network.NetworkUtil.setType(previous);
        }
    }

    @Test
    public void offlineReaderEntryAllowsCachedPages() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType previous =
            com.theskyc.nreader.utility.network.NetworkUtil.getType();
        com.theskyc.nreader.utility.network.NetworkUtil.setType(
            com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Gallery gallery = new Gallery(application, DETAIL, null, false);
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", gallery);
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                ReflectionHelpers.callInstanceMethod(activity, "openPagedReader",
                    ReflectionHelpers.ClassParameter.from(int.class, 1));
                Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
                assertEquals(ZoomActivity.class.getName(), opened.getComponent().getClassName());
                assertEquals(1, opened.getIntExtra(application.getPackageName() + ".PAGE", 0));
                com.theskyc.nreader.adapters.GalleryAdapter adapter = ReflectionHelpers.getField(activity, "adapter");
                ReflectionHelpers.callInstanceMethod(adapter, "startGallery",
                    ReflectionHelpers.ClassParameter.from(int.class, 1));
                opened = Shadows.shadowOf(activity).getNextStartedActivity();
                assertEquals(ZoomActivity.class.getName(), opened.getComponent().getClassName());
            }
            intent.putExtra(application.getPackageName() + ".ZOOM", 1);
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                Intent opened = Shadows.shadowOf(controller.get()).getNextStartedActivity();
                assertEquals(ZoomActivity.class.getName(), opened.getComponent().getClassName());
                assertEquals(1, opened.getIntExtra(application.getPackageName() + ".PAGE", 0));
            }
        } finally {
            com.theskyc.nreader.utility.network.NetworkUtil.setType(previous);
        }
    }

    @Test
    public void downloadedGalleryLoadsCommentsUsingItsId() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        OkHttpClient previous = Global.client;
        com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType previousNetwork =
            com.theskyc.nreader.utility.network.NetworkUtil.getType();
        CountDownLatch requested = new CountDownLatch(1);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            com.theskyc.nreader.utility.network.NetworkUtil.setType(
                com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                if (chain.request().url().encodedPath().endsWith("/galleries/117/comments")) requested.countDown();
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create("{\"result\":[],\"num_pages\":0}", null)).build();
            }).build();
            File folder = new File(application.getCacheDir(), "local-comments-test");
            assertTrue(folder.isDirectory() || folder.mkdirs());
            File page = new File(folder, "1.jpg");
            File id = new File(folder, ".117");
            assertTrue(page.isFile() || page.createNewFile());
            assertTrue(id.isFile() || id.createNewFile());
            LocalGallery gallery = new LocalGallery(folder, true);
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", gallery);
            intent.putExtra(application.getPackageName() + ".ISLOCAL", true);
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                TabLayout tabs = activity.findViewById(R.id.gallery_tabs);
                tabs.getTabAt(2).select();
                assertTrue(requested.await(5, TimeUnit.SECONDS));
                TextView message = activity.findViewById(R.id.comments_message);
                String emptyMessage = activity.getString(R.string.gallery_comments_empty);
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!emptyMessage.contentEquals(message.getText()) && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertEquals(emptyMessage, message.getText().toString());
                assertEquals(View.VISIBLE, message.getVisibility());
            }
        } finally {
            Global.client = previous;
            com.theskyc.nreader.utility.network.NetworkUtil.setType(previousNetwork);
        }
    }

    @Test
    public void incompleteFavoriteOpensOneShellWithKnownMetadata() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        GalleryOpenGate.release();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Gallery original = new Gallery(application, DETAIL, null, false);
            Queries.FavoriteTable.addFavorite(new SimpleGallery(original));
            Gallery partial = Queries.GalleryTable.galleryFromId(application, 117);
            assertTrue(partial.getGalleryData().isIncomplete());
            try (ActivityController<FavoriteActivity> controller = Robolectric.buildActivity(FavoriteActivity.class).setup()) {
                FavoriteActivity activity = controller.get();
                FavoriteAdapter adapter = ReflectionHelpers.getField(activity, "adapter");
                ReflectionHelpers.callInstanceMethod(adapter, "startGallery",
                    ReflectionHelpers.ClassParameter.from(Gallery.class, partial));
                ReflectionHelpers.callInstanceMethod(adapter, "startGallery",
                    ReflectionHelpers.ClassParameter.from(Gallery.class, partial));
                Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
                assertTrue(opened != null);
                SimpleGallery shell = opened.getParcelableExtra(application.getPackageName() + ".GALLERY");
                assertEquals(117, shell.getId());
                assertEquals(original.getTitle(), shell.getTitle());
                assertEquals(original.getPageCount(), shell.getPageCount());
                assertEquals(null, Shadows.shadowOf(activity).getNextStartedActivity());
            }
        } finally {
            GalleryOpenGate.release();
        }
    }

    @Test
    public void cacheLookupRejectsLegacyAndTruncatedPageRecords() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            android.database.sqlite.SQLiteDatabase db = database.getWritableDatabase();
            Global.initFromShared(application);
            Queries.GalleryTable.insert(new Gallery(application, DETAIL, null, false));
            assertTrue(Queries.GalleryTable.completeCachedGalleryFromId(application, 117) != null);
            ContentValues values = new ContentValues();
            for (String pages : new String[]{"legacy", "2;/cover.png;/thumb.png;/1.png;", "partial-v1;1;cover"}) {
                values.put(Queries.GalleryTable.PAGES, pages);
                db.update(Queries.GalleryTable.TABLE_NAME, values, Queries.GalleryTable.IDGALLERY + "=?", new String[]{"117"});
                assertEquals(null, Queries.GalleryTable.completeCachedGalleryFromId(application, 117));
            }
            Queries.GalleryTable.insert(new Gallery(application, DETAIL, null, false));
            values.clear();
            values.put(Queries.GalleryTable.MEDIAID, 0);
            db.update(Queries.GalleryTable.TABLE_NAME, values, Queries.GalleryTable.IDGALLERY + "=?", new String[]{"117"});
            assertEquals(null, Queries.GalleryTable.completeCachedGalleryFromId(application, 117));
        }
    }

    @Test
    public void shellDisablesActionsUntilDetailArrives() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(DETAIL, null)).build();
            }).build();
            String listTitle = "A long gallery title that wraps onto several lines before details load";
            Gallery full = new Gallery(application,
                DETAIL.replace("\"pretty\":\"Test\"", "\"pretty\":\"" + listTitle + "\""), null, false);
            String withLanguage = DETAIL.replace("\"num_pages\":1,",
                "\"num_pages\":1,\"tags\":[{\"id\":12227,\"count\":1,\"name\":\"english\",\"type\":\"language\"}],");
            Gallery english = new Gallery(application, withLanguage, null, false);
            assertEquals(com.theskyc.nreader.api.enums.Language.ENGLISH, new SimpleGallery(english).getLanguage());
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new SimpleGallery(full));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(listTitle, activity.getTitle().toString());
                assertFalse(activity.findViewById(R.id.gallery_read).isEnabled());
                assertFalse(loadProblemMenuItem(activity).isVisible());
                View shellCover = activity.findViewById(R.id.gallery_cover);
                assertEquals(activity.getResources().getDimensionPixelSize(R.dimen.gallery_detail_cover_height),
                    shellCover.getLayoutParams().height);
                int shellCoverWidth = shellCover.getLayoutParams().width;
                View header = (View) shellCover.getParent().getParent();
                int headerWidth = Math.round(320 * activity.getResources().getDisplayMetrics().density);
                header.measure(View.MeasureSpec.makeMeasureSpec(headerWidth, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                header.layout(0, 0, headerWidth, header.getMeasuredHeight());
                View loadingActions = activity.findViewById(R.id.gallery_reading_actions);
                int loadingButtonTop = loadingActions.getTop();
                int loadingButtonHeight = loadingActions.getHeight();
                MaterialButton loadingButton = activity.findViewById(R.id.gallery_read);
                assertTrue(loadingButton.getIcon() instanceof IndeterminateDrawable);
                assertEquals(loadingButton.getIconSize(), loadingButton.getIcon().getIntrinsicWidth());
                assertEquals(null, loadingButton.getIconTint());
                assertEquals(activity.getString(R.string.gallery_loading_details),
                    activity.findViewById(R.id.gallery_read).getContentDescription());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.gallery_shell_language).getVisibility());
                assertEquals("ID 117", ((android.widget.TextView) activity.findViewById(R.id.id_num)).getText().toString());
                activity.findViewById(R.id.id_num).performClick();
                android.content.ClipboardManager clipboard = activity.getSystemService(android.content.ClipboardManager.class);
                assertEquals("117", clipboard.getPrimaryClip().getItemAt(0).getText().toString());
                Menu menu = ((Toolbar) activity.findViewById(R.id.toolbar)).getMenu();
                activity.onCreateOptionsMenu(menu);
                assertFalse(menu.findItem(R.id.manage_status).isVisible());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.gallery_metadata).getVisibility());
                assertEquals(View.GONE, activity.findViewById(R.id.favorite_stat).getVisibility());
                ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getTabAt(1).select();
                assertEquals(View.VISIBLE, activity.findViewById(R.id.gallery_pages_status).getVisibility());
                assertTrue(((CircularProgressIndicator) activity.findViewById(R.id.gallery_pages_loading)).isIndeterminate());
                assertEquals(View.GONE, activity.findViewById(R.id.refresher).getVisibility());
                activity.onCreateOptionsMenu(menu);
                assertFalse(menu.findItem(R.id.change_view).isVisible());

                release.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                assertEquals(activity.getResources().getDimensionPixelSize(R.dimen.gallery_detail_cover_height),
                    activity.findViewById(R.id.gallery_cover).getLayoutParams().height);
                assertEquals(shellCoverWidth, activity.findViewById(R.id.gallery_cover).getLayoutParams().width);
                View loadedHeader = (View) activity.findViewById(R.id.gallery_cover).getParent().getParent();
                loadedHeader.measure(View.MeasureSpec.makeMeasureSpec(headerWidth, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                loadedHeader.layout(0, 0, headerWidth, loadedHeader.getMeasuredHeight());
                View loadedActions = activity.findViewById(R.id.gallery_reading_actions);
                assertEquals(loadingButtonTop, loadedActions.getTop());
                assertEquals(loadingButtonHeight, loadedActions.getHeight());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.gallery_shell_language).getVisibility());
                assertEquals("ID 117", ((android.widget.TextView) activity.findViewById(R.id.id_num)).getText().toString());
                activity.findViewById(R.id.id_num).performClick();
                assertEquals("117", clipboard.getPrimaryClip().getItemAt(0).getText().toString());
                assertEquals(View.GONE, activity.findViewById(R.id.gallery_pages_status).getVisibility());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.refresher).getVisibility());
            } finally {
                release.countDown();
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void listTitleSurvivesCacheRefreshAndRecreation() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Gallery cached = new Gallery(application, DETAIL, null, false);
            Queries.GalleryTable.insert(cached);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                String path = chain.request().url().encodedPath();
                if (path.endsWith("/comments")) {
                    return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(200).message("OK").body(ResponseBody.create("{\"result\":[],\"num_pages\":0}", null)).build();
                }
                if (!path.endsWith("/galleries/117")) {
                    return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(404).message("Not Found").body(ResponseBody.create("", null)).build();
                }
                entered.countDown();
                try {
                    if (!release.await(30, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                String refreshed = DETAIL.replace("\"pretty\":\"Test\"", "\"pretty\":\"Updated\"");
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(refreshed, null)).build();
            }).build();
            String title = "[Group] Test [English]";
            SimpleGallery shell = SimpleGallery.fromV2ListItem(application, new JSONObject()
                .put("id", 117).put("media_id", "1").put("english_title", title).put("num_pages", 1));
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", shell);
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                assertEquals("Test", ((Gallery) ReflectionHelpers.getField(activity, "gallery")).getTitle());
                assertEquals(title, activity.getTitle().toString());
                assertEquals(title, ((android.widget.TextView) activity.findViewById(R.id.gallery_title)).getText().toString());

                release.countDown();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!"Updated".equals(((Gallery) ReflectionHelpers.getField(activity, "gallery")).getTitle())
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertEquals("Updated", ((Gallery) ReflectionHelpers.getField(activity, "gallery")).getTitle());
                assertEquals(title, activity.getTitle().toString());
                assertEquals(title, ((android.widget.TextView) activity.findViewById(R.id.gallery_title)).getText().toString());
                android.content.ClipboardManager clipboard = activity.getSystemService(android.content.ClipboardManager.class);
                copyTitleFromMenu(activity.findViewById(R.id.toolbar), title, clipboard);

                controller.recreate();
                GalleryActivity recreated = controller.get();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(title, recreated.getTitle().toString());
                assertEquals(title, ((android.widget.TextView) recreated.findViewById(R.id.gallery_title)).getText().toString());
                copyTitleFromMenu(recreated.findViewById(R.id.toolbar), title, clipboard);
            } finally {
                release.countDown();
            }
        } finally {
            Global.client = previous;
        }
    }

    private static MenuItem loadProblemMenuItem(GalleryActivity activity) {
        Menu menu = new MenuBuilder(activity);
        activity.onCreateOptionsMenu(menu);
        return menu.findItem(R.id.gallery_load_problem);
    }

    private static void layoutReadingHeader(GalleryActivity activity) {
        View row = activity.findViewById(R.id.gallery_reading_actions);
        View header = (View) row.getParent();
        int width = Math.round(420 * activity.getResources().getDisplayMetrics().density);
        header.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        header.layout(0, 0, width, header.getMeasuredHeight());
    }

    private static MaterialButton assertRefreshAction(GalleryActivity activity) {
        layoutReadingHeader(activity);
        MaterialButton retry = activity.findViewById(R.id.gallery_read_secondary);
        assertEquals(View.VISIBLE, retry.getVisibility());
        assertEquals(activity.getString(R.string.gallery_retry_refresh), retry.getText().toString());
        return retry;
    }

    private static void copyTitleFromMenu(View toolbar, String title,
                                          android.content.ClipboardManager clipboard) {
        assertTrue(toolbar.performLongClick());
        java.util.List<com.google.android.material.button.MaterialButton> actions =
            ContextMenuTestSupport.actions(toolbar);
        assertEquals(toolbar.getResources().getString(R.string.context_copy_title),
            actions.get(0).getText().toString());
        actions.get(0).performClick();
        assertEquals(title, clipboard.getPrimaryClip().getItemAt(0).getText().toString());
    }

    @Test
    public void entriesWithoutListTitleUsePreferredDetailTitle() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        OkHttpClient previous = Global.client;
        com.theskyc.nreader.api.enums.TitleType previousTitleType = Global.getTitleType();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            ReflectionHelpers.setStaticField(Global.class, "titleType", com.theskyc.nreader.api.enums.TitleType.ENGLISH);
            String detail = DETAIL.replace("\"pretty\":\"Test\"", "\"pretty\":\"Test\",\"english\":\"English title\"");
            Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
                new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(detail, null)).build()).build();
            for (String entryTitle : new String[]{null, "", " \t "}) {
                Intent intent = new Intent(application, GalleryActivity.class);
                intent.putExtra(application.getPackageName() + ".GALLERY", entryTitle == null
                    ? new Gallery(application, detail, null, false)
                    : SimpleGallery.fromV2ListItem(application, new JSONObject()
                        .put("id", 117).put("media_id", "1").put("english_title", entryTitle).put("num_pages", 1)));
                try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                    GalleryActivity activity = controller.get();
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                    while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                        && System.nanoTime() < deadline) {
                        Shadows.shadowOf(Looper.getMainLooper()).idle();
                        Thread.sleep(10);
                    }
                    assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                    assertEquals("English title", activity.getTitle().toString());
                    assertEquals("English title", ((android.widget.TextView) activity.findViewById(R.id.gallery_title)).getText().toString());
                }
            }
        } finally {
            Global.client = previous;
            ReflectionHelpers.setStaticField(Global.class, "titleType", previousTitleType);
        }
    }

    @Test
    public void cachedDetailRestoresPendingPositionAfterProgressLoads() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                throw new IOException("Offline");
            }).build();
            Gallery cached = new Gallery(application, DETAIL, null, false);
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new SimpleGallery(cached));
            Bundle state = new Bundle();
            state.putBoolean("continuousReader", true);
            state.putInt("readerPage", 1);
            state.putFloat("readerOffset", 0.25f);
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup(state)) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "positionReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "positionReady"));
                assertFalse(ReflectionHelpers.getField(activity, "detailReady"));
                assertTrue(ReflectionHelpers.getField(activity, "pendingPosition") != null);
                Queries.GalleryTable.insert(cached);
                long generation = ReflectionHelpers.getField(activity, "detailRequestGeneration");
                ReflectionHelpers.callInstanceMethod(activity, "loadCachedDetail",
                    ReflectionHelpers.ClassParameter.from(int.class, 117),
                    ReflectionHelpers.ClassParameter.from(long.class, generation),
                    ReflectionHelpers.ClassParameter.from(long.class, AuthStore.identityGeneration()),
                    ReflectionHelpers.ClassParameter.from(String.class, Utility.getBaseUrl()),
                    ReflectionHelpers.ClassParameter.from(long.class, Global.getMirrorGeneration()));
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                assertEquals(null, ReflectionHelpers.getField(activity, "pendingPosition"));
            } finally {
                release.countDown();
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void refreshWaitsForReaderToCloseAndPreservesTagExpansion() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Gallery cached = new Gallery(application, DETAIL, null, false);
            Queries.GalleryTable.insert(cached);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                String refreshed = DETAIL.replace("\"pretty\":\"Test\"", "\"pretty\":\"Updated\"");
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(refreshed, null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new SimpleGallery(cached));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                Object oldAdapter = ReflectionHelpers.getField(activity, "detailsAdapter");
                boolean[] expanded = ReflectionHelpers.getField(oldAdapter, "expandedTags");
                expanded[0] = true;
                ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getTabAt(1).select();
                controller.pause();
                release.countDown();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (ReflectionHelpers.getField(activity, "pendingDetailRefresh") == null
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "pendingDetailRefresh") != null);
                assertEquals("Test", activity.getTitle().toString());
                controller.resume();
                assertTrue(ReflectionHelpers.getField(activity, "pendingDetailRefresh") != null);
                ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getTabAt(0).select();
                assertEquals("Test", activity.getTitle().toString());
                assertEquals("Updated", ((Gallery) ReflectionHelpers.getField(activity, "gallery")).getTitle());
                assertEquals(null, ReflectionHelpers.getField(activity, "pendingDetailRefresh"));
                Object newAdapter = ReflectionHelpers.getField(activity, "detailsAdapter");
                assertSame(oldAdapter, newAdapter);
                boolean[] refreshedExpansion = ReflectionHelpers.getField(newAdapter, "expandedTags");
                assertTrue(refreshedExpansion[0]);
            } finally {
                release.countDown();
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void invalidNetworkRefreshDoesNotDiscardDisplayedCache() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Gallery cached = new Gallery(application, DETAIL, null, false);
            com.theskyc.nreader.async.database.Queries.GalleryTable.insert(cached);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                String wrongId = DETAIL.replace("\"id\":117", "\"id\":118");
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(wrongId, null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new SimpleGallery(cached));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                release.countDown();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (ReflectionHelpers.getField(activity, "detailRequest") != null
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                assertEquals(117, ((Gallery) ReflectionHelpers.getField(activity, "gallery")).getId());
            } finally {
                release.countDown();
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void cacheArrivingAfterNetworkFailureKeepsRetryAvailable() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> new Response.Builder()
                .request(chain.request()).protocol(Protocol.HTTP_1_1).code(503).message("offline")
                .body(ResponseBody.create("{}", null)).build()).build();
            Gallery cached = new Gallery(application, DETAIL, null, false);
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new SimpleGallery(cached));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailRefreshFailed"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailRefreshFailed"));
                assertFalse(ReflectionHelpers.getField(activity, "detailReady"));
                Queries.GalleryTable.insert(cached);
                long generation = ReflectionHelpers.getField(activity, "detailRequestGeneration");
                ReflectionHelpers.callInstanceMethod(activity, "loadCachedDetail",
                    ReflectionHelpers.ClassParameter.from(int.class, 117),
                    ReflectionHelpers.ClassParameter.from(long.class, generation),
                    ReflectionHelpers.ClassParameter.from(long.class, AuthStore.identityGeneration()),
                    ReflectionHelpers.ClassParameter.from(String.class, Utility.getBaseUrl()),
                    ReflectionHelpers.ClassParameter.from(long.class, Global.getMirrorGeneration()));
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                assertTrue(loadProblemMenuItem(activity).isVisible());
                assertRefreshAction(activity);
                assertTrue(activity.findViewById(R.id.gallery_read).isEnabled());
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void rateLimitedDetailDisplaysRateLimitMessage() throws Exception {
        assertRateLimitedDetailMessage(60000, true, true);
    }

    @Test
    public void serverRateLimitedDetailDisplaysRetryTime() throws Exception {
        assertRateLimitedDetailMessage(120000, false, true);
    }

    @Test
    public void rateLimitedDetailFallsBackForUnrepresentableWait() throws Exception {
        assertRateLimitedDetailMessage(Long.MAX_VALUE, false, false);
    }

    private void assertRateLimitedDetailMessage(long wait, boolean local, boolean hasTime) throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                throw new com.theskyc.nreader.api.ApiRateLimitException(wait, local);
            }).build();
            Gallery gallery = new Gallery(application, DETAIL, null, false);
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new SimpleGallery(gallery));
            long requestWindowStart = System.currentTimeMillis();
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailRefreshFailed"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(ReflectionHelpers.getField(activity, "detailRefreshFailed"));
                MenuItem loadProblem = loadProblemMenuItem(activity);
                assertTrue(loadProblem.isVisible());
                assertTrue(activity.onOptionsItemSelected(loadProblem));
                TextView dialogMessage = ShadowDialog.getLatestDialog().findViewById(android.R.id.message);
                android.widget.TextView pages = activity.findViewById(R.id.gallery_pages_message);
                String message = dialogMessage.getText().toString();
                long requestWindowEnd = System.currentTimeMillis();
                assertEquals(message, pages.getText().toString());
                if (hasTime) {
                    // The UI formats only to the minute, and the request can cross a minute boundary.
                    long minuteMillis = TimeUnit.MINUTES.toMillis(1);
                    long firstMinute = (requestWindowStart + wait) / minuteMillis * minuteMillis;
                    long lastMinute = (requestWindowEnd + wait) / minuteMillis * minuteMillis;
                    boolean retryTimeMatches = false;
                    for (long retryTime = firstMinute; retryTime <= lastMinute; retryTime += minuteMillis) {
                        String time = com.theskyc.nreader.utility.LocalizedDateTime.formatDeadline(activity, retryTime);
                        if (message.equals(activity.getString(R.string.api_rate_limited_until, time))) {
                            retryTimeMatches = true;
                            break;
                        }
                    }
                    assertTrue("Retry time should reflect the request's rate limit: " + message, retryTimeMatches);
                } else assertEquals(activity.getString(R.string.api_rate_limited), message);
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void cachedDetailSurvivesFailedNetworkRefresh() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1);
        AtomicInteger requests = new AtomicInteger();
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Gallery cached = new Gallery(application, DETAIL, null, false);
            com.theskyc.nreader.async.database.Queries.GalleryTable.insert(cached);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                entered.countDown();
                if (requests.incrementAndGet() > 1) {
                    return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(200).message("OK").body(ResponseBody.create(DETAIL, null)).build();
                }
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(503).message("offline").body(ResponseBody.create("{}", null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new SimpleGallery(cached));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while ((!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    || !Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailRefreshFailed"))
                    || !Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "positionReady")))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                assertTrue(loadProblemMenuItem(activity).isVisible());
                assertTrue(activity.findViewById(R.id.gallery_read).isEnabled());
                assertRefreshAction(activity).performClick();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while ((requests.get() < 2 || ReflectionHelpers.getField(activity, "detailRequest") != null)
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(2, requests.get());
                assertFalse(loadProblemMenuItem(activity).isVisible());
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void completeLocalCacheAppearsBeforeNetworkRefresh() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Gallery cached = new Gallery(application, DETAIL, null, false);
            com.theskyc.nreader.async.database.Queries.GalleryTable.insert(cached);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(DETAIL, null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new SimpleGallery(cached));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                assertEquals("Test", activity.getTitle().toString());
            } finally {
                release.countDown();
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void recentDetailCacheDisplaysBeforeNetworkAndSurvivesFailure() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            AuthStore.clear(application);
            String payload = DETAIL.substring(0, DETAIL.length() - 1) + ",\"tags\":[]}";
            payload = payload.replace("\"pretty\":\"Test\"", "\"pretty\":\"Cached\"");
            GalleryDetailCacheStore.Request cacheRequest = GalleryDetailCacheStore.beginRequest(Utility.getBaseUrl(), null, 117);
            try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(application)) {
                assertTrue(store.save(cacheRequest, payload, System.currentTimeMillis()));
            } finally {
                GalleryDetailCacheStore.finishRequest(cacheRequest);
            }
            Gallery shellSource = new Gallery(application, DETAIL, null, false);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(503).message("offline").body(ResponseBody.create("{}", null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new SimpleGallery(shellSource));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                Gallery displayed = ReflectionHelpers.getField(activity, "gallery");
                assertEquals("Cached", displayed.getTitle());
                assertEquals("Test", activity.getTitle().toString());
                release.countDown();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailRefreshFailed"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                assertEquals(displayed, ReflectionHelpers.getField(activity, "gallery"));
                assertEquals("Cached", displayed.getTitle());
                assertTrue(loadProblemMenuItem(activity).isVisible());
                assertTrue(activity.findViewById(R.id.gallery_read).isEnabled());
            }
        } finally {
            release.countDown();
            AuthStore.clear(application);
            Global.client = previous;
        }
    }

    @Test
    public void destroyingDetailCancelsRelatedTagRequest() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch relatedEntered = new CountDownLatch(1), releaseRelated = new CountDownLatch(1);
        AtomicReference<Call> relatedCall = new AtomicReference<>();
        OkHttpClient previous = Global.client;
        String detailWithRelated = DETAIL.substring(0, DETAIL.length() - 1)
            + ",\"related\":[{\"id\":118,\"media_id\":\"2\",\"thumbnail\":\"galleries/2/thumb.jpg\","
            + "\"english_title\":\"Related\",\"num_pages\":1,\"tag_ids\":[12345]}]}";
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                boolean tags = chain.request().url().encodedPath().endsWith("/tags/ids");
                if (tags) {
                    relatedCall.set(chain.call());
                    relatedEntered.countDown();
                    try {
                        if (!releaseRelated.await(15, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new IOException(error);
                    }
                }
                String body = tags ? "[{\"id\":12345,\"name\":\"artist\",\"type\":\"artist\",\"count\":1}]"
                    : detailWithRelated;
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(body, null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY",
                new SimpleGallery(new Gallery(application, DETAIL, null, false)));
            ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup();
            try {
                GalleryActivity activity = controller.get();
                assertTrue(relatedEntered.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                Gallery gallery = ReflectionHelpers.getField(activity, "gallery");
                Object subscription = ReflectionHelpers.getField(activity, "detailRequest");
                assertTrue(subscription != null);
                Object entry = ReflectionHelpers.getField(subscription, "entry");
                Thread inspector = ReflectionHelpers.getField(entry, "inspector");
                controller.pause().stop().destroy();
                assertTrue(relatedCall.get().isCanceled());
                releaseRelated.countDown();
                inspector.join(5000);
                assertFalse(inspector.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(gallery.getRelated().isEmpty());
            } finally {
                releaseRelated.countDown();
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void mainDetailIsReadyWhileRelatedTagsAreStillLoading() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch relatedEntered = new CountDownLatch(1);
        CountDownLatch releaseRelated = new CountDownLatch(1);
        OkHttpClient previous = Global.client;
        String detailWithRelated = DETAIL.substring(0, DETAIL.length() - 1)
            + ",\"related\":[{}, {\"id\":118,\"media_id\":\"2\",\"thumbnail\":\"galleries/2/thumb.jpg\","
            + "\"english_title\":\"Related\",\"num_pages\":1,\"tag_ids\":[12345]}]}";
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                boolean tags = chain.request().url().encodedPath().endsWith("/tags/ids");
                if (tags) {
                    relatedEntered.countDown();
                    try {
                        if (!releaseRelated.await(15, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new IOException(error);
                    }
                }
                String body = tags ? "[{\"id\":12345,\"name\":\"test artist\",\"type\":\"artist\",\"count\":1}]"
                    : detailWithRelated;
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(body, null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY",
                new SimpleGallery(new Gallery(application, DETAIL, null, false)));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(relatedEntered.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                Gallery gallery = ReflectionHelpers.getField(activity, "gallery");
                assertTrue(gallery.getRelated().isEmpty());
                releaseRelated.countDown();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (gallery.getRelated().isEmpty() && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertEquals(1, gallery.getRelated().size());
                assertEquals(118, gallery.getRelated().get(0).getId());
            } finally {
                releaseRelated.countDown();
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void invalidDetailKeepsRetryVisibleAndRetryLoadsCorrectGallery() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        AtomicInteger requests = new AtomicInteger();
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                String response = requests.incrementAndGet() == 1
                    ? DETAIL.replace("\"id\":117", "\"id\":118") : DETAIL;
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(response, null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY",
                new SimpleGallery(new Gallery(application, DETAIL, null, false)));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while ((requests.get() == 0 || !Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailRefreshFailed")))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(loadProblemMenuItem(activity).isVisible());
                layoutReadingHeader(activity);
                MaterialButton retry = activity.findViewById(R.id.gallery_read);
                assertTrue(retry.isEnabled());
                assertEquals(activity.getString(R.string.retry), retry.getText().toString());
                assertEquals(View.GONE, activity.findViewById(R.id.gallery_read_secondary).getVisibility());
                assertEquals(null, retry.getIcon());
                ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getTabAt(1).select();
                assertEquals(View.VISIBLE, activity.findViewById(R.id.gallery_pages_retry).getVisibility());
                ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getTabAt(0).select();
                activity.findViewById(R.id.gallery_read).performClick();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                assertEquals(2, requests.get());
                assertEquals(117, ((Gallery) ReflectionHelpers.getField(activity, "gallery")).getId());
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void accountChangeBeforeCachedDetailDeliveryDiscardsResult() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            AuthStore.clear(application);
            Gallery cached = new Gallery(application, DETAIL, null, false);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                throw new IOException("Offline");
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new SimpleGallery(cached));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                for (Thread thread : Thread.getAllStackTraces().keySet())
                    if (thread.getName().equals("gallery-cache-117")) thread.join(5000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertFalse(ReflectionHelpers.getField(activity, "detailReady"));
                Queries.GalleryTable.insert(cached);
                long generation = ReflectionHelpers.getField(activity, "detailRequestGeneration");
                ReflectionHelpers.callInstanceMethod(activity, "loadCachedDetail",
                    ReflectionHelpers.ClassParameter.from(int.class, 117),
                    ReflectionHelpers.ClassParameter.from(long.class, generation),
                    ReflectionHelpers.ClassParameter.from(long.class, AuthStore.identityGeneration()),
                    ReflectionHelpers.ClassParameter.from(String.class, Utility.getBaseUrl()),
                    ReflectionHelpers.ClassParameter.from(long.class, Global.getMirrorGeneration()));
                for (Thread thread : Thread.getAllStackTraces().keySet())
                    if (thread.getName().equals("gallery-cache-117")) thread.join(5000);
                AuthStore.saveApiKey(application, "test-identity", true);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertFalse(ReflectionHelpers.getField(activity, "detailReady"));
            }
        } finally {
            release.countDown();
            AuthStore.clear(application);
            Global.client = previous;
        }
    }

    @Test
    public void accountChangeDiscardsRefreshPendingWhileReading() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            AuthStore.clear(application);
            Gallery cached = new Gallery(application, DETAIL, null, false);
            Queries.GalleryTable.insert(cached);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                String refreshed = DETAIL.replace("\"pretty\":\"Test\"", "\"pretty\":\"Updated\"");
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(refreshed, null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", new SimpleGallery(cached));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getTabAt(1).select();
                release.countDown();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (ReflectionHelpers.getField(activity, "pendingDetailRefresh") == null
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "pendingDetailRefresh") != null);
                AuthStore.saveApiKey(application, "test-identity", true);
                ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getTabAt(0).select();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals("Test", activity.getTitle().toString());
                assertEquals(null, ReflectionHelpers.getField(activity, "pendingDetailRefresh"));
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                assertTrue(loadProblemMenuItem(activity).isVisible());
            }
        } finally {
            release.countDown();
            AuthStore.clear(application);
            Global.client = previous;
        }
    }

    @Test
    public void downloadedFallbackOpensOnlyOnExplicitActionAndKeepsCurrentPage() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
                new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(503).message("offline").body(ResponseBody.create("{}", null)).build()).build();
            File folder = new File(application.getCacheDir(), "fallback-test");
            assertTrue(folder.isDirectory() || folder.mkdirs());
            File page = new File(folder, "1.jpg");
            assertTrue(page.isFile() || page.createNewFile());
            LocalGallery local = new LocalGallery(folder, true);
            assertTrue(local.isValid());
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY",
                new SimpleGallery(new Gallery(application, DETAIL, null, false)));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailRefreshFailed"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailRefreshFailed"));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                layoutReadingHeader(activity);
                int retryOnlyHeight = activity.findViewById(R.id.gallery_reading_actions).getHeight();
                assertEquals(View.GONE, activity.findViewById(R.id.gallery_read_secondary).getVisibility());
                ReflectionHelpers.setField(activity, "localFallbackGallery", local);
                ReflectionHelpers.setField(activity, "localFallbackIdentity", AuthStore.identityGeneration());
                ReflectionHelpers.setField(activity, "localFallbackSource", Utility.getBaseUrl());
                ReflectionHelpers.setField(activity, "localFallbackMirrorGeneration", Global.getMirrorGeneration());
                ReflectionHelpers.callInstanceMethod(activity, "detailLoadingState",
                    ReflectionHelpers.ClassParameter.from(boolean.class, false));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                layoutReadingHeader(activity);
                assertEquals(null, Shadows.shadowOf(activity).getNextStartedActivity());
                MaterialButton open = activity.findViewById(R.id.gallery_read_secondary);
                assertEquals(View.VISIBLE, open.getVisibility());
                assertEquals(activity.getString(R.string.gallery_open_local_copy), open.getText().toString());
                assertEquals(retryOnlyHeight, activity.findViewById(R.id.gallery_reading_actions).getHeight());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.gallery_pages_local).getVisibility());
                open.performClick();
                open.performClick();
                Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
                assertTrue(opened != null);
                assertTrue(opened.getBooleanExtra(application.getPackageName() + ".ISLOCAL", false));
                assertEquals(null, Shadows.shadowOf(activity).getNextStartedActivity());
                assertFalse(activity.isFinishing());
                controller.pause().resume();
                open.performClick();
                assertTrue(Shadows.shadowOf(activity).getNextStartedActivity() != null);
            }
        } finally {
            GalleryOpenGate.release();
            Global.client = previous;
        }
    }

    @Test
    public void accountChangeAfterFailureAllowsRetryWithCurrentIdentity() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            AuthStore.clear(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                int call = calls.incrementAndGet();
                if (call == 1) {
                    entered.countDown();
                    try {
                        if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new IOException(error);
                    }
                }
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(call == 1 ? 503 : 200).message("test")
                    .body(ResponseBody.create(call == 1 ? "{}" : DETAIL, null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY",
                new SimpleGallery(new Gallery(application, DETAIL, null, false)));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                Object subscription = ReflectionHelpers.getField(activity, "detailRequest");
                Object entry = ReflectionHelpers.getField(subscription, "entry");
                Thread inspector = ReflectionHelpers.getField(entry, "inspector");
                ExecutorService delivery = ReflectionHelpers.getField(entry, "delivery");
                release.countDown();
                inspector.join(5000);
                assertTrue(delivery.awaitTermination(5, TimeUnit.SECONDS));
                AuthStore.saveApiKey(application, "test-identity", true);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(loadProblemMenuItem(activity).isVisible());
                assertEquals(null, Shadows.shadowOf(activity).getNextStartedActivity());
                activity.retryDetailLoading();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(activity, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(activity, "detailReady"));
                assertEquals(2, calls.get());
            }
        } finally {
            release.countDown();
            AuthStore.clear(application);
            Global.client = previous;
        }
    }

    @Test
    public void accountChangeFailureCancelsBlockedRelatedRequest() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch relatedEntered = new CountDownLatch(1), releaseRelated = new CountDownLatch(1);
        AtomicReference<Call> relatedCall = new AtomicReference<>();
        OkHttpClient previous = Global.client;
        String detailWithRelated = DETAIL.substring(0, DETAIL.length() - 1)
            + ",\"related\":[{\"id\":118,\"media_id\":\"2\",\"thumbnail\":\"galleries/2/thumb.jpg\","
            + "\"english_title\":\"Related\",\"num_pages\":1,\"tag_ids\":[12345]}]}";
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            AuthStore.clear(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                boolean tags = chain.request().url().encodedPath().endsWith("/tags/ids");
                if (tags) {
                    relatedCall.set(chain.call());
                    relatedEntered.countDown();
                    try {
                        if (!releaseRelated.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new IOException(error);
                    }
                }
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(tags ? "[]" : detailWithRelated, null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY",
                new SimpleGallery(new Gallery(application, DETAIL, null, false)));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(relatedEntered.await(5, TimeUnit.SECONDS));
                Object subscription = ReflectionHelpers.getField(activity, "detailRequest");
                com.theskyc.nreader.api.GalleryDetailRequests.Callback callback =
                    ReflectionHelpers.getField(subscription, "callback");
                AuthStore.saveApiKey(application, "test-identity", true);
                callback.onFailure(new IOException("Account identity changed"));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(relatedCall.get().isCanceled());
                assertEquals(null, ReflectionHelpers.getField(activity, "detailRequest"));
                assertTrue(loadProblemMenuItem(activity).isVisible());
            }
        } finally {
            releaseRelated.countDown();
            AuthStore.clear(application);
            Global.client = previous;
        }
    }

    @Test
    public void accountChangeBeforeUiDeliveryRejectsDetail() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        OkHttpClient previous = Global.client;
        CountDownLatch release = new CountDownLatch(1), entered = new CountDownLatch(1);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            AuthStore.clear(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(DETAIL, null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY",
                new SimpleGallery(new Gallery(application, DETAIL, null, false)));
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                Object subscription = ReflectionHelpers.getField(activity, "detailRequest");
                Object entry = ReflectionHelpers.getField(subscription, "entry");
                Thread inspector = ReflectionHelpers.getField(entry, "inspector");
                ExecutorService delivery = ReflectionHelpers.getField(entry, "delivery");
                release.countDown();
                inspector.join(5000);
                assertFalse(inspector.isAlive());
                assertTrue(delivery.awaitTermination(5, TimeUnit.SECONDS));
                AuthStore.saveApiKey(application, "test-identity", true);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertFalse(ReflectionHelpers.getField(activity, "detailReady"));
                assertTrue(loadProblemMenuItem(activity).isVisible());
            }
        } finally {
            release.countDown();
            AuthStore.clear(application);
            Global.client = previous;
        }
    }

    @Test
    public void twoDetailActivitiesShareRequestWhenOneCloses() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<Call> call = new AtomicReference<>();
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                requests.incrementAndGet();
                call.set(chain.call());
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(DETAIL, null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY",
                new SimpleGallery(new Gallery(application, DETAIL, null, false)));
            ActivityController<GalleryActivity> first = Robolectric.buildActivity(GalleryActivity.class, intent).setup();
            try (ActivityController<GalleryActivity> second = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                first.pause().stop().destroy();
                assertFalse(call.get().isCanceled());
                release.countDown();
                GalleryActivity remaining = second.get();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(ReflectionHelpers.getField(remaining, "detailReady"))
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(ReflectionHelpers.getField(remaining, "detailReady"));
                assertEquals(1, requests.get());
            } finally {
                release.countDown();
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void destroyingShellCancelsDetailRequest() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Call> call = new AtomicReference<>();
        OkHttpClient previous = Global.client;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                call.set(chain.call());
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(DETAIL, null)).build();
            }).build();
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY",
                new SimpleGallery(new Gallery(application, DETAIL, null, false)));
            ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup();
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                controller.pause().stop().destroy();
                assertTrue(call.get().isCanceled());
            } finally {
                release.countDown();
            }
        } finally {
            Global.client = previous;
        }
    }
}
