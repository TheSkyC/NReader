package com.theskyc.nreader;

import android.app.Application;
import android.os.Looper;
import android.view.MenuItem;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import com.bumptech.glide.request.Request;
import com.bumptech.glide.request.target.DrawableImageViewTarget;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.OnlineFavoritePageStore;
import com.theskyc.nreader.async.database.SearchPageStore;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.AccountRuntimeTestScope;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class MainActivityRequestTest {
    @Rule public final AccountRuntimeTestScope accountRuntimeScope = new AccountRuntimeTestScope();

    @Test public void galleryListRateLimitShowsRetryTime() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        app.deleteDatabase("Entries.db");
        Global.initFromShared(app);
        OkHttpClient previous = Global.client;
        AtomicInteger listRequests = new AtomicInteger();
        long requestWindowStart = System.currentTimeMillis();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            if ("/api/v2/galleries".equals(chain.request().url().encodedPath())) {
                listRequests.incrementAndGet();
                throw new com.theskyc.nreader.api.ApiRateLimitException(60000, true);
            }
            throw new java.io.IOException("Unexpected request");
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                MainActivity activity = controller.get();
                InspectorV3 inspector = (InspectorV3) fieldValue(activity, "inspector");
                inspector.join(5000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, listRequests.get());
                android.widget.TextView message = activity.findViewById(R.id.content_state_message);
                long requestWindowEnd = System.currentTimeMillis();
                long firstMinute = (requestWindowStart + 60000) / 60000 * 60000;
                long lastMinute = (requestWindowEnd + 60000) / 60000 * 60000;
                boolean retryTimeMatches = false;
                for (long retryTime = firstMinute; retryTime <= lastMinute; retryTime += 60000) {
                    String time = com.theskyc.nreader.utility.LocalizedDateTime.formatDeadline(activity, retryTime);
                    if (activity.getString(R.string.api_rate_limited_until, time)
                        .contentEquals(message.getText())) {
                        retryTimeMatches = true;
                        break;
                    }
                }
                assertTrue("Retry time should reflect the request's one-minute rate limit", retryTimeMatches);
                assertEquals(android.view.View.VISIBLE, activity.findViewById(R.id.content_state_action).getVisibility());
            }
        } finally {
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
        }
    }

    @Test public void searchActionPassesCurrentSearchQueryToEditor() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        OkHttpClient previous = Global.client;
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(503).message("fixture").body(ResponseBody.create("{}", null)).build()).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            android.content.Intent launch = new android.content.Intent(app, MainActivity.class)
                .putExtra(app.getPackageName() + ".SEARCHMODE", true)
                .putExtra(app.getPackageName() + ".QUERY", "artist:test + 猫");
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class, launch).setup()) {
                MainActivity activity = controller.get();
                android.view.Menu menu = new androidx.appcompat.view.menu.MenuBuilder(activity);
                activity.onOptionsItemSelected(menu.add(0, R.id.search, 0, "Search"));
                android.content.Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
                assertEquals(SearchActivity.class.getName(), opened.getComponent().getClassName());
                assertEquals("artist:test + 猫", opened.getStringExtra(app.getPackageName() + SearchActivity.INITIAL_QUERY_EXTRA));
                assertTrue(opened.getBooleanExtra(app.getPackageName() + SearchActivity.FOCUS_SEARCH_EXTRA, false));
            }
        } finally {
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
        }
    }

    @Test public void imageRecoveryFollowsPolicyAndActivityLifecycle() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        org.robolectric.util.ReflectionHelpers.setStaticField(Global.class, "usageWifi", Global.DataUsageType.FULL);
        org.robolectric.util.ReflectionHelpers.setStaticField(Global.class, "usageMobile", Global.DataUsageType.NONE);
        com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
        OkHttpClient previous = Global.client;
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(503).message("fixture").body(ResponseBody.create("{}", null)).build()).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                MainActivity activity = controller.get();
                AtomicInteger reloads = new AtomicInteger();
                activity.adapter = new com.theskyc.nreader.adapters.ListAdapter(activity) {
                    @Override public void reloadAttachedCovers() { reloads.incrementAndGet(); }
                };
                com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.METERED);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(0, reloads.get());
                com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, reloads.get());
                com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
                com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(2, reloads.get());
                com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI);
                com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals("A stale online event must not reload while offline", 2, reloads.get());
                controller.pause().stop();
                com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(2, reloads.get());
                controller.start().resume();
                assertEquals(3, reloads.get());
            }
        } finally {
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            Global.initFromShared(app);
            com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
        }
    }

    @Test public void imageRecoveryRebindsAttachedHomeCoverWithCurrentPolicy() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        org.robolectric.util.ReflectionHelpers.setStaticField(Global.class, "usageWifi", Global.DataUsageType.FULL);
        com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
        OkHttpClient previous = Global.client;
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(503).message("fixture").body(ResponseBody.create("{}", null)).build()).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                MainActivity activity = controller.get();
                InspectorV3 inspector = (InspectorV3) fieldValue(activity, "inspector");
                inspector.join(5000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                com.theskyc.nreader.api.components.Gallery gallery = new com.theskyc.nreader.api.components.Gallery(
                    null, "{\"id\":123,\"num_pages\":1,\"pages\":[{\"path\":\"1.jpg\"}]}", null, false);
                com.theskyc.nreader.api.SimpleGallery card = new com.theskyc.nreader.api.SimpleGallery(gallery);
                org.robolectric.util.ReflectionHelpers.setField(card, "thumbnail", android.net.Uri.parse("http://127.0.0.1:1/cover.png"));
                activity.adapter.restartDataset(java.util.Collections.singletonList(card));
                androidx.recyclerview.widget.RecyclerView recycler = activity.findViewById(R.id.recycler);
                recycler.measure(android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(1000, android.view.View.MeasureSpec.EXACTLY));
                recycler.layout(0, 0, 600, 1000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                androidx.recyclerview.widget.RecyclerView.ViewHolder holder = recycler.findViewHolderForAdapterPosition(0);
                assertNotNull(holder);
                android.widget.ImageView cover = holder.itemView.findViewById(R.id.image);
                Request offline = new DrawableImageViewTarget(cover).getRequest();
                assertNotNull(offline);
                com.bumptech.glide.request.BaseRequestOptions<?> offlineOptions =
                    org.robolectric.util.ReflectionHelpers.getField(offline, "requestOptions");
                assertTrue((boolean) org.robolectric.util.ReflectionHelpers.getField(offlineOptions, "onlyRetrieveFromCache"));

                com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Request online = new DrawableImageViewTarget(cover).getRequest();
                assertNotSame(offline, online);
                assertTrue(offline.isCleared());
                com.bumptech.glide.request.BaseRequestOptions<?> onlineOptions =
                    org.robolectric.util.ReflectionHelpers.getField(online, "requestOptions");
                assertFalse((boolean) org.robolectric.util.ReflectionHelpers.getField(onlineOptions, "onlyRetrieveFromCache"));

                DrawableImageViewTarget target = new DrawableImageViewTarget(cover);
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
                com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
                com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertSame(completed, target.getRequest());
                assertEquals(0, clears.get());
                target.setRequest(null);
            }
        } finally {
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            Global.initFromShared(app);
            com.theskyc.nreader.utility.network.NetworkUtil.setType(com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
        }
    }

    @Test public void cachedBrowseStatusShowsFailureAndClearsAfterRefresh() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        OkHttpClient previous = Global.client;
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(503).message("fixture").body(ResponseBody.create("{}", null)).build()).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                MainActivity activity = controller.get();
                InspectorV3 inspector = (InspectorV3) fieldValue(activity, "inspector");
                inspector.join(5000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();

                android.view.View status = activity.findViewById(R.id.cached_content_indicator_button);
                assertNotNull(status);
                assertEquals(android.view.View.GONE, status.getVisibility());

                InspectorV3.InspectorResponse response =
                    (InspectorV3.InspectorResponse) fieldValue(activity, "resetDataset");
                response.onCacheHit(java.util.Collections.emptyList(), System.currentTimeMillis());
                assertEquals(android.view.View.VISIBLE, status.getVisibility());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                float originalX = status.getX();
                java.util.Map<String, ?> savedPosition = new java.util.HashMap<>(
                    app.getSharedPreferences("cache_status_position", 0).getAll());
                long downTime = android.os.SystemClock.uptimeMillis();
                android.view.MotionEvent down = android.view.MotionEvent.obtain(downTime, downTime,
                    android.view.MotionEvent.ACTION_DOWN, 100, 100, 0);
                status.dispatchTouchEvent(down);
                down.recycle();
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(
                    android.view.ViewConfiguration.getLongPressTimeout() + 50));
                android.view.MotionEvent move = android.view.MotionEvent.obtain(downTime,
                    android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_MOVE, 20, 20, 0);
                status.dispatchTouchEvent(move);
                move.recycle();
                assertTrue(status.getX() < originalX);
                android.view.MotionEvent.PointerProperties[] pointers = new android.view.MotionEvent.PointerProperties[2];
                android.view.MotionEvent.PointerCoords[] coordinates = new android.view.MotionEvent.PointerCoords[2];
                for (int index = 0; index < 2; index++) {
                    pointers[index] = new android.view.MotionEvent.PointerProperties();
                    pointers[index].id = index;
                    pointers[index].toolType = android.view.MotionEvent.TOOL_TYPE_FINGER;
                    coordinates[index] = new android.view.MotionEvent.PointerCoords();
                    coordinates[index].x = index == 0 ? 20 : 10;
                    coordinates[index].y = index == 0 ? 20 : 0;
                    coordinates[index].pressure = 1f;
                    coordinates[index].size = 1f;
                }
                android.view.MotionEvent secondFinger = android.view.MotionEvent.obtain(downTime,
                    android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_POINTER_DOWN
                        | (1 << android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    2, pointers, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0);
                activity.dispatchTouchEvent(secondFinger);
                secondFinger.recycle();
                android.view.MotionEvent up = android.view.MotionEvent.obtain(downTime,
                    android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_UP, 20, 20, 0);
                status.dispatchTouchEvent(up);
                up.recycle();
                assertEquals(originalX, status.getX(), 0.01f);
                assertEquals(savedPosition, app.getSharedPreferences("cache_status_position", 0).getAll());

                int[] location = new int[2];
                status.getLocationInWindow(location);
                float buttonX = location[0] + status.getWidth() / 2f;
                float buttonY = location[1] + status.getHeight() / 2f;
                downTime = android.os.SystemClock.uptimeMillis();
                down = android.view.MotionEvent.obtain(downTime, downTime,
                    android.view.MotionEvent.ACTION_DOWN, 10, 10, 0);
                activity.dispatchTouchEvent(down);
                down.recycle();
                coordinates[0].x = 10;
                coordinates[0].y = 10;
                coordinates[1].x = buttonX;
                coordinates[1].y = buttonY;
                secondFinger = android.view.MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(),
                    android.view.MotionEvent.ACTION_POINTER_DOWN | (1 << android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    2, pointers, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0);
                activity.dispatchTouchEvent(secondFinger);
                secondFinger.recycle();
                // Model the ACTION_DOWN that split dispatch can deliver to the second target.
                android.view.MotionEvent splitDown = android.view.MotionEvent.obtain(downTime,
                    android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_DOWN, 100, 100, 0);
                status.dispatchTouchEvent(splitDown);
                splitDown.recycle();
                assertFalse(status.isPressed());
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(
                    android.view.ViewConfiguration.getLongPressTimeout() + 50));
                android.view.MotionEvent splitMove = android.view.MotionEvent.obtain(downTime,
                    android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_MOVE, 20, 20, 0);
                status.dispatchTouchEvent(splitMove);
                splitMove.recycle();
                assertEquals(originalX, status.getX(), 0.01f);
                coordinates[1].x -= 80;
                move = android.view.MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(),
                    android.view.MotionEvent.ACTION_MOVE, 2, pointers, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0);
                activity.dispatchTouchEvent(move);
                move.recycle();
                secondFinger = android.view.MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(),
                    android.view.MotionEvent.ACTION_POINTER_UP | (1 << android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    2, pointers, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0);
                activity.dispatchTouchEvent(secondFinger);
                secondFinger.recycle();
                up = android.view.MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(),
                    android.view.MotionEvent.ACTION_UP, 10, 10, 0);
                activity.dispatchTouchEvent(up);
                up.recycle();
                assertEquals(originalX, status.getX(), 0.01f);
                assertEquals(savedPosition, app.getSharedPreferences("cache_status_position", 0).getAll());

                response.onFailure(new java.io.IOException("fixture failure"));
                assertEquals(activity.getString(R.string.cached_content_status_failed), status.getContentDescription());
                assertTrue(status.performClick());
                androidx.appcompat.app.AlertDialog dialog =
                    (androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog();
                assertTrue(dialog.isShowing());
                android.widget.TextView title = dialog.findViewById(androidx.appcompat.R.id.alertTitle);
                assertNotNull(title);
                assertEquals(activity.getString(R.string.cached_content_status_title), title.getText());
                assertTrue(dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).isEnabled());
                assertTrue(dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).isEnabled());
                dialog.dismiss();

                response.onSuccess(java.util.Collections.emptyList());
                assertEquals(android.view.View.GONE, status.getVisibility());
            }
        } finally {
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
        }
    }

    @Test public void favoriteSearchKeepsCacheIndicatorOnItsNormalTimeout() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        OkHttpClient previous = Global.client;
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(503).message("fixture").body(ResponseBody.create("{}", null)).build()).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            android.content.Intent intent = new android.content.Intent(app, MainActivity.class)
                .putExtra(app.getPackageName() + ".FAVORITE", true);
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                MainActivity activity = controller.get();
                InspectorV3 inspector = (InspectorV3) fieldValue(activity, "inspector");
                inspector.join(5000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                com.theskyc.nreader.components.views.CacheStatusIndicator indicator =
                    activity.findViewById(R.id.cached_content_indicator);
                android.view.View button = activity.findViewById(R.id.cached_content_indicator_button);
                com.theskyc.nreader.components.widgets.InlineSearchBar search = activity.findViewById(R.id.favorite_search_bar);
                indicator.showStatus(false, "Cached content");
                search.show();
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(8));
                assertTrue(search.isEditing());
                assertEquals(android.view.View.GONE, button.getVisibility());
                search.hide();
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
                assertEquals(android.view.View.GONE, button.getVisibility());
            }
        } finally {
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
        }
    }

    @Test public void expiredAccountTagsDoNotBlockPublicBrowse() {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        app.getSharedPreferences("Settings", 0).edit()
            .putBoolean(app.getString(R.string.preference_key_use_account_tag), true).commit();
        Global.initFromShared(app);
        com.theskyc.nreader.settings.Login.initLogin(app);
        assertTrue(AuthSessionStore.replace(app,
            AuthSessionStore.tokenCookies("fixture-access", "fixture-refresh"), null));
        assertTrue(com.theskyc.nreader.settings.Login.wantsAccountTag());
        app.getSharedPreferences("Auth", 0).edit().putBoolean("session_rejected", true).commit();
        assertFalse(com.theskyc.nreader.settings.Login.wantsAccountTag());
        try {
            assertTrue(AuthSessionStore.hasStoredSession(app));
            assertNull(AuthSessionStore.identity(app));
        } finally {
            AuthSessionStore.clear(app);
            app.getSharedPreferences("Settings", 0).edit()
                .remove(app.getString(R.string.preference_key_use_account_tag)).commit();
            com.theskyc.nreader.settings.Login.initLogin(app);
        }
    }

    @Test public void restoreDuringBlacklistLoadRetriesAfterOldRequestFinishes() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        app.getSharedPreferences("Settings", 0).edit()
            .putBoolean(app.getString(R.string.preference_key_use_account_tag), true).commit();
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "restore-load-fixture", true);
        com.theskyc.nreader.settings.Login.initLogin(app);
        OkHttpClient previous = Global.client;
        CountDownLatch first = new CountDownLatch(1), release = new CountDownLatch(1), second = new CountDownLatch(1);
        AtomicInteger blacklistCalls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            boolean blacklist = chain.request().url().encodedPath().endsWith("/blacklist");
            if (blacklist && blacklistCalls.incrementAndGet() == 1) {
                first.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(exception);
                }
            } else if (blacklist) second.countDown();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture").body(ResponseBody.create(blacklist
                    ? "{\"count\":0,\"tags\":[]}" : "{\"num_pages\":1,\"result\":[]}", null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                assertTrue(first.await(5, TimeUnit.SECONDS));
                com.theskyc.nreader.settings.Login.beginOnlineTagsRestore();
                com.theskyc.nreader.settings.Login.endOnlineTagsRestore();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                release.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (second.getCount() != 0 && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.yield();
                }
                assertEquals(0, second.getCount());
            }
        } finally {
            release.countDown();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
            com.theskyc.nreader.settings.Login.updateUser(null);
            app.getSharedPreferences("Settings", 0).edit()
                .remove(app.getString(R.string.preference_key_use_account_tag)).commit();
            com.theskyc.nreader.settings.Login.initLogin(app);
        }
    }

    @Test public void staleBlacklistLoadWaitsForConcurrentMutation() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        app.getSharedPreferences("Settings", 0).edit()
            .putBoolean(app.getString(R.string.preference_key_use_account_tag), true).commit();
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "load-mutation-fixture", true);
        com.theskyc.nreader.settings.Login.initLogin(app);
        OkHttpClient previous = Global.client;
        CountDownLatch loadEntered = new CountDownLatch(1), releaseLoad = new CountDownLatch(1);
        CountDownLatch initialFeed = new CountDownLatch(1);
        CountDownLatch feedAfterMutation = new CountDownLatch(1);
        AtomicInteger feedCalls = new AtomicInteger();
        com.theskyc.nreader.api.components.Tag tag = new com.theskyc.nreader.api.components.Tag(
            "fixture", 1, 2_000_004_251, com.theskyc.nreader.api.enums.TagType.TAG,
            com.theskyc.nreader.api.enums.TagStatus.DEFAULT);
        String expectedFilter = tag.toQueryTag(com.theskyc.nreader.api.enums.TagStatus.AVOIDED);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            okhttp3.HttpUrl url = chain.request().url();
            String path = url.encodedPath();
            boolean blacklist = path.endsWith("/blacklist");
            if (blacklist) {
                loadEntered.countDown();
                try {
                    if (!releaseLoad.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(exception);
                }
            } else if ("/api/v2/galleries".equals(path) || "/api/v2/search".equals(path)) {
                feedCalls.incrementAndGet();
                String query = url.queryParameter("query");
                if (query != null && query.contains(expectedFilter)) feedAfterMutation.countDown();
                else initialFeed.countDown();
            } else {
                throw new java.io.IOException("Unexpected test request");
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture").body(ResponseBody.create(blacklist
                    ? "{\"count\":0,\"tags\":[]}"
                    : "{\"num_pages\":1,\"result\":[{\"id\":42,\"media_id\":\"1\",\"num_pages\":1}]}", null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            String identity = AuthStore.activeIdentity(app);
            assertTrue(com.theskyc.nreader.settings.Login.replaceOnlineTags(app, identity,
                com.theskyc.nreader.settings.Login.beginOnlineTagsLoad(app, identity), java.util.Collections.emptyList()));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                MainActivity activity = controller.get();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!initialFeed.await(10, TimeUnit.MILLISECONDS) && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                }
                assertEquals("Initial gallery request did not start", 0, initialFeed.getCount());
                InspectorV3 inspector = (InspectorV3) fieldValue(activity, "inspector");
                inspector.join(5000);
                assertFalse(inspector.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                java.lang.reflect.Method load = MainActivity.class.getDeclaredMethod("loadInitialOnlineTags", InspectorV3.class);
                load.setAccessible(true);
                load.invoke(activity, inspector);
                assertTrue(loadEntered.await(5, TimeUnit.SECONDS));
                long operation = com.theskyc.nreader.settings.Login.beginOnlineTagMutation(app, identity);
                assertTrue(operation > 0);
                releaseLoad.countDown();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (fieldValue(activity, "blacklistLoadingInspector") != null && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.yield();
                }
                assertNull(fieldValue(activity, "blacklistLoadingInspector"));
                assertTrue(((SwipeRefreshLayout) activity.findViewById(R.id.refresher)).isRefreshing());
                assertNotEquals(android.view.View.VISIBLE, activity.findViewById(R.id.content_state).getVisibility());
                assertEquals("Feed restarted while the mutation was pending", 1, feedCalls.get());
                assertTrue(com.theskyc.nreader.settings.Login.finishOnlineTagMutation(app, identity, operation, tag, true));
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (feedAfterMutation.getCount() != 0 && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertEquals("Feed did not resume with the updated blacklist", 0, feedAfterMutation.getCount());
            }
        } finally {
            releaseLoad.countDown();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
            com.theskyc.nreader.settings.Login.updateUser(null);
            app.getSharedPreferences("Settings", 0).edit()
                .remove(app.getString(R.string.preference_key_use_account_tag)).commit();
            com.theskyc.nreader.settings.Login.initLogin(app);
        }
    }

    private static Object fieldValue(MainActivity activity, String name) throws Exception {
        java.lang.reflect.Field field = MainActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(activity);
    }

    @Test public void feedWaitsForPendingBlacklistMutation() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        app.getSharedPreferences("Settings", 0).edit()
            .putBoolean(app.getString(R.string.preference_key_use_account_tag), true).commit();
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "pending-mutation-fixture", true);
        com.theskyc.nreader.settings.Login.initLogin(app);
        OkHttpClient previous = Global.client;
        AtomicInteger requests = new AtomicInteger();
        CountDownLatch feed = new CountDownLatch(1);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            feed.countDown();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture")
                .body(ResponseBody.create("{\"num_pages\":1,\"result\":[]}", null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            String identity = AuthStore.activeIdentity(app);
            com.theskyc.nreader.api.components.Tag tag = new com.theskyc.nreader.api.components.Tag(
                "pending-fixture", 1, 4250, com.theskyc.nreader.api.enums.TagType.TAG,
                com.theskyc.nreader.api.enums.TagStatus.DEFAULT);
            assertTrue(com.theskyc.nreader.settings.Login.replaceOnlineTags(app, identity,
                com.theskyc.nreader.settings.Login.beginOnlineTagsLoad(app, identity), java.util.Collections.emptyList()));
            long operation = com.theskyc.nreader.settings.Login.beginOnlineTagMutation(app, identity);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(0, requests.get());
                assertTrue(com.theskyc.nreader.settings.Login.finishOnlineTagMutation(app, identity, operation, tag, true));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (feed.getCount() != 0 && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.yield();
                }
                assertEquals(0, feed.getCount());
            }
        } finally {
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
            com.theskyc.nreader.settings.Login.updateUser(null);
            app.getSharedPreferences("Settings", 0).edit()
                .remove(app.getString(R.string.preference_key_use_account_tag)).commit();
            com.theskyc.nreader.settings.Login.initLogin(app);
        }
    }

    @Test public void favoritePageClearsOldAccountAndLoadsNewAccount() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "favorite-first-fixture", true);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        OkHttpClient previous = Global.client;
        CountDownLatch secondEntered = new CountDownLatch(1), release = new CountDownLatch(1);
        CountDownLatch filterBlocked = new CountDownLatch(1), releaseFilter = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean switched = new java.util.concurrent.atomic.AtomicBoolean();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            if (!chain.request().url().encodedPath().endsWith("/favorites")) {
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(404).message("fixture").body(ResponseBody.create("{}", null)).build();
            }
            int number = calls.incrementAndGet();
            if (switched.get()) {
                secondEntered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(exception);
                }
            }
            String body = "{\"num_pages\":1,\"result\":[{\"id\":" + number
                + ",\"media_id\":\"1\",\"num_pages\":1}]}";
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture").body(ResponseBody.create(body, null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            android.content.Intent intent = new android.content.Intent(app, MainActivity.class)
                .putExtra(app.getPackageName() + ".FAVORITE", true);
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                MainActivity activity = controller.get();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (activity.adapter.getItemCount() == 0 && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.yield();
                }
                assertEquals(1, activity.adapter.getItemCount());
                java.lang.reflect.Field executorField = activity.adapter.getClass().getDeclaredField("filterExecutor");
                executorField.setAccessible(true);
                java.util.concurrent.ExecutorService executor =
                    (java.util.concurrent.ExecutorService) executorField.get(activity.adapter);
                executor.execute(() -> {
                    filterBlocked.countDown();
                    try { releaseFilter.await(); } catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
                });
                assertTrue(filterBlocked.await(5, TimeUnit.SECONDS));
                activity.adapter.setLoadedFilters(false, false, 2, false);
                switched.set(true);
                AuthStore.saveApiKey(app, "favorite-second-fixture", true);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(secondEntered.await(5, TimeUnit.SECONDS));
                assertEquals(0, activity.adapter.getItemCount());
                releaseFilter.countDown();
                executor.submit(() -> {}).get(5, TimeUnit.SECONDS);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(0, activity.adapter.getItemCount());
                release.countDown();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (activity.adapter.getItemCount() == 0 && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.yield();
                }
                assertEquals(1, activity.adapter.getItemCount());
            }
        } finally {
            release.countDown();
            releaseFilter.countDown();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
        }
    }

    @Test public void invalidatedFavoritePageQueuedForUiReportsFailureAndEnds() throws Exception {
        invalidatedFavoritePageQueuedForUiReportsFailureAndEnds(false);
    }

    @Test public void favoritePageStartedDuringMutationCannotDeliverAfterItFinishes() throws Exception {
        invalidatedFavoritePageQueuedForUiReportsFailureAndEnds(true);
    }

    @Test public void activeFavoriteMutationDoesNotShowConnectionErrorBeforeReload() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "favorite-mutation-ui-fixture", true);
        String identity = com.theskyc.nreader.api.OnlineFavoriteClient.sessionIdentity(app);
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(app);
        store.clearAccount(identity);
        OkHttpClient previous = Global.client;
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> new Response.Builder()
            .request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
            .body(ResponseBody.create("{\"num_pages\":1,\"result\":"
                + "[{\"id\":704,\"media_id\":\"1\",\"num_pages\":1}]}", null))
            .build()).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            android.content.Intent intent = new android.content.Intent(app, MainActivity.class)
                .putExtra(app.getPackageName() + ".FAVORITE", true);
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                MainActivity activity = controller.get();
                InspectorV3 initial = (InspectorV3) fieldValue(activity, "inspector");
                initial.join(5000);
                assertFalse(initial.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, activity.adapter.getItemCount());
                OnlineFavoritePageStore.Mutation mutation = OnlineFavoritePageStore.beginMutation(app, identity);
                try {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    assertEquals(0, activity.adapter.getItemCount());
                    assertEquals(android.view.View.GONE,
                        activity.findViewById(R.id.content_state).getVisibility());
                    assertTrue(((SwipeRefreshLayout) activity.findViewById(R.id.refresher)).isRefreshing());
                } finally {
                    OnlineFavoritePageStore.finishMutation(app, mutation, false);
                }
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                InspectorV3 reloaded = (InspectorV3) fieldValue(activity, "inspector");
                assertNotSame(initial, reloaded);
                reloaded.join(5000);
                assertFalse(reloaded.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, activity.adapter.getItemCount());
                assertEquals(android.view.View.GONE,
                    activity.findViewById(R.id.content_state).getVisibility());
                assertFalse(((SwipeRefreshLayout) activity.findViewById(R.id.refresher)).isRefreshing());
            }
        } finally {
            store.close();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
        }
    }

    private void invalidatedFavoritePageQueuedForUiReportsFailureAndEnds(boolean duringMutation) throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "favorite-queued-fixture", true);
        String identity = com.theskyc.nreader.api.OnlineFavoriteClient.sessionIdentity(app);
        String firstUrl = "https://nhentai.net/api/v2/favorites?page=1";
        String secondUrl = "https://nhentai.net/api/v2/favorites?page=2";
        String first = "{\"num_pages\":2,\"result\":[{\"id\":701,\"media_id\":\"1\",\"num_pages\":1}]}";
        String second = "{\"num_pages\":2,\"result\":[{\"id\":702,\"media_id\":\"1\",\"num_pages\":1}]}";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(app);
        store.clearAccount(identity);
        OnlineFavoritePageStore.Request firstWrite = store.beginRequest(identity, firstUrl);
        assertTrue(store.save(firstWrite, first, 2, 100));
        store.finishRequest(firstWrite);
        OnlineFavoritePageStore.Request secondWrite = store.beginRequest(identity, secondUrl);
        assertTrue(store.save(secondWrite, second, 2, 100));
        store.finishRequest(secondWrite);

        OkHttpClient previous = Global.client;
        CountDownLatch secondEntered = new CountDownLatch(1), releaseSecond = new CountDownLatch(1);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            boolean secondPage = "2".equals(chain.request().url().queryParameter("page"));
            if (secondPage) {
                secondEntered.countDown();
                try {
                    if (!releaseSecond.await(10, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(exception);
                }
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture").body(ResponseBody.create(secondPage ? second : first, null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            android.content.Intent intent = new android.content.Intent(app, MainActivity.class)
                .putExtra(app.getPackageName() + ".FAVORITE", true);
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                MainActivity activity = controller.get();
                InspectorV3 initial = (InspectorV3) fieldValue(activity, "inspector");
                initial.join(5000);
                assertFalse(initial.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                java.util.List<String> events = new java.util.ArrayList<>();
                InspectorV3 request = InspectorV3.favoriteInspector(app, null, 2,
                    new InspectorV3.DefaultInspectorResponse() {
                        @Override public void onStart() { events.add("start"); }
                        @Override public void onCacheHit(java.util.List<com.theskyc.nreader.api.components.GenericGallery> galleries,
                                                         long syncedAt) { events.add("cache"); }
                        @Override public void onSuccess(java.util.List<com.theskyc.nreader.api.components.GenericGallery> galleries) {
                            events.add("success");
                        }
                        @Override public void onFailure(Exception error) { events.add("failure"); }
                        @Override public void onEnd() { events.add("end"); }
                    });
                java.lang.reflect.Field inspectorField = MainActivity.class.getDeclaredField("inspector");
                inspectorField.setAccessible(true);
                inspectorField.set(activity, request);
                java.lang.reflect.Method start = MainActivity.class.getDeclaredMethod("startInspector");
                start.setAccessible(true);
                OnlineFavoritePageStore.Mutation mutation = duringMutation
                    ? OnlineFavoritePageStore.beginMutation(app, identity) : null;
                try {
                    start.invoke(activity);
                    assertTrue(secondEntered.await(5, TimeUnit.SECONDS));
                    if (!duringMutation) {
                        OnlineFavoritePageStore.Request changed = store.beginRequest(identity, firstUrl);
                        assertTrue(store.save(changed,
                            "{\"num_pages\":2,\"result\":[{\"id\":703,\"media_id\":\"1\",\"num_pages\":1}]}", 2, 200));
                        store.finishRequest(changed);
                    }
                } finally {
                    if (mutation != null) OnlineFavoritePageStore.finishMutation(app, mutation, false);
                }
                releaseSecond.countDown();
                request.join(5000);
                assertFalse(request.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(java.util.Arrays.asList("start", "failure", "end"), events);
            }
        } finally {
            releaseSecond.countDown();
            store.close();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
        }
    }

    @Test public void invalidatedFavoriteBookmarkPageRetriesFromFirstPage() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "favorite-bookmark-fixture", true);
        String identity = com.theskyc.nreader.api.OnlineFavoriteClient.sessionIdentity(app);
        String firstUrl = "https://nhentai.net/api/v2/favorites?page=1";
        String first = "{\"num_pages\":2,\"result\":[{\"id\":731,\"media_id\":\"1\",\"num_pages\":1}]}";
        String changedFirst = "{\"num_pages\":2,\"result\":[{\"id\":732,\"media_id\":\"1\",\"num_pages\":1}]}";
        String second = "{\"num_pages\":2,\"result\":[{\"id\":733,\"media_id\":\"1\",\"num_pages\":1}]}";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(app);
        store.clearAccount(identity);
        OnlineFavoritePageStore.Request seed = store.beginRequest(identity, firstUrl);
        assertTrue(store.save(seed, first, 2, 100));
        store.finishRequest(seed);
        OkHttpClient previous = Global.client;
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger lastPage = new AtomicInteger(-1);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            int page = Integer.parseInt(chain.request().url().queryParameter("page"));
            lastPage.set(page);
            if (page == 2) {
                entered.countDown();
                try {
                    if (!release.await(10, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(exception);
                }
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture").body(ResponseBody.create(page == 2 ? second : changedFirst, null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            android.content.Intent intent = new android.content.Intent(app, MainActivity.class)
                .putExtra(app.getPackageName() + ".BYBOOKMARK", true)
                .putExtra(app.getPackageName() + ".INSPECTOR",
                    InspectorV3.favoriteInspector(app, null, 2, new InspectorV3.DefaultInspectorResponse() {}));
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                MainActivity activity = controller.get();
                InspectorV3 request = (InspectorV3) fieldValue(activity, "inspector");
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(0, activity.adapter.getItemCount());
                OnlineFavoritePageStore.Request changed = store.beginRequest(identity, firstUrl);
                assertTrue(store.save(changed, changedFirst, 2, 200));
                store.finishRequest(changed);
                release.countDown();
                request.join(5000);
                assertFalse(request.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                android.view.View retry = activity.findViewById(R.id.content_state_action);
                assertEquals(android.view.View.VISIBLE, retry.getVisibility());
                retry.performClick();
                InspectorV3 retried = (InspectorV3) fieldValue(activity, "inspector");
                assertEquals(1, retried.getPage());
                retried.join(5000);
                assertFalse(retried.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, lastPage.get());
                assertEquals(1, activity.adapter.getItemCount());
            }
        } finally {
            release.countDown();
            store.close();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
        }
    }

    @Test public void displayedFavoriteAppendIsRemovedWhenInvalidatedDuringRefresh() throws Exception {
        displayedFavoriteAppendIsRemovedWhenInvalidated(0);
    }

    @Test public void rejectedFavoriteMutationReloadsDisplayedListAfterBarrierEnds() throws Exception {
        rejectedFavoriteMutationReloadsDisplayedListAfterBarrierEnds(0);
    }

    @Test public void favoriteMutationReloadsWhenUiNotificationsArriveAfterCompletion() throws Exception {
        rejectedFavoriteMutationReloadsDisplayedListAfterBarrierEnds(1);
    }

    @Test public void favoriteMutationReloadsAfterActivityRestarts() throws Exception {
        rejectedFavoriteMutationReloadsDisplayedListAfterBarrierEnds(2);
    }

    @Test public void favoriteMutationReloadWaitsForAllConcurrentMutations() throws Exception {
        rejectedFavoriteMutationReloadsDisplayedListAfterBarrierEnds(3);
    }

    @Test public void favoriteMutationDoesNotReloadAfterAccountSwitch() throws Exception {
        rejectedFavoriteMutationReloadsDisplayedListAfterBarrierEnds(4);
    }

    private void rejectedFavoriteMutationReloadsDisplayedListAfterBarrierEnds(int scenario) throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "favorite-reload-fixture", true);
        String identity = com.theskyc.nreader.api.OnlineFavoriteClient.sessionIdentity(app);
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(app);
        store.clearAccount(identity);
        OkHttpClient previous = Global.client;
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> new Response.Builder()
            .request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
            .body(ResponseBody.create("{\"num_pages\":1,\"result\":[{\"id\":714,\"media_id\":\"1\",\"num_pages\":1}]}", null))
            .build()).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            android.content.Intent intent = new android.content.Intent(app, MainActivity.class)
                .putExtra(app.getPackageName() + ".FAVORITE", true);
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                MainActivity activity = controller.get();
                InspectorV3 initial = (InspectorV3) fieldValue(activity, "inspector");
                initial.join(5000);
                assertFalse(initial.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, activity.adapter.getItemCount());
                OnlineFavoritePageStore.Mutation mutation = OnlineFavoritePageStore.beginMutation(app, identity);
                OnlineFavoritePageStore.Mutation second = scenario == 3
                    ? OnlineFavoritePageStore.beginMutation(app, identity) : null;
                try {
                    if (scenario != 1) {
                        Shadows.shadowOf(Looper.getMainLooper()).idle();
                        assertEquals(0, activity.adapter.getItemCount());
                    }
                    if (scenario == 2) controller.pause().stop();
                    if (scenario == 4) {
                        AuthStore.saveApiKey(app, "favorite-reload-other-fixture", true);
                        Shadows.shadowOf(Looper.getMainLooper()).idle();
                        InspectorV3 switched = (InspectorV3) fieldValue(activity, "inspector");
                        switched.join(5000);
                        assertFalse(switched.isAlive());
                        Shadows.shadowOf(Looper.getMainLooper()).idle();
                        assertEquals(1, activity.adapter.getItemCount());
                        initial = switched;
                    }
                } finally {
                    OnlineFavoritePageStore.finishMutation(app, mutation, false);
                }
                if (second != null) {
                    try {
                        Shadows.shadowOf(Looper.getMainLooper()).idle();
                        assertEquals(0, activity.adapter.getItemCount());
                    } finally {
                        OnlineFavoritePageStore.finishMutation(app, second, false);
                    }
                }
                if (scenario == 2) controller.start().resume();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                InspectorV3 reloaded = (InspectorV3) fieldValue(activity, "inspector");
                if (scenario == 4) assertSame(initial, reloaded);
                else assertNotSame(initial, reloaded);
                reloaded.join(5000);
                assertFalse(reloaded.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, activity.adapter.getItemCount());
            }
        } finally {
            store.close();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
        }
    }

    @Test public void displayedFavoriteAppendIsRemovedWhenInvalidatedAfterRefresh() throws Exception {
        displayedFavoriteAppendIsRemovedWhenInvalidated(1);
    }

    @Test public void earlierFavoriteAppendIsRemovedAfterAdvancingToAnotherPage() throws Exception {
        displayedFavoriteAppendIsRemovedWhenInvalidated(2);
    }

    @Test public void favoritePagesAreRecheckedAfterActivityRestarts() throws Exception {
        displayedFavoriteAppendIsRemovedWhenInvalidated(3);
    }

    private void displayedFavoriteAppendIsRemovedWhenInvalidated(int scenario) throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "favorite-displayed-fixture", true);
        String identity = com.theskyc.nreader.api.OnlineFavoriteClient.sessionIdentity(app);
        String firstUrl = "https://nhentai.net/api/v2/favorites?page=1";
        String secondUrl = "https://nhentai.net/api/v2/favorites?page=2";
        String first = "{\"num_pages\":2,\"result\":[{\"id\":711,\"media_id\":\"1\",\"num_pages\":1}]}";
        String second = "{\"num_pages\":2,\"result\":[{\"id\":712,\"media_id\":\"1\",\"num_pages\":1}]}";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(app);
        store.clearAccount(identity);
        OnlineFavoritePageStore.Request firstWrite = store.beginRequest(identity, firstUrl);
        assertTrue(store.save(firstWrite, first, 2, 100));
        store.finishRequest(firstWrite);
        OnlineFavoritePageStore.Request secondWrite = store.beginRequest(identity, secondUrl);
        assertTrue(store.save(secondWrite, second, 2, 100));
        store.finishRequest(secondWrite);

        OkHttpClient previous = Global.client;
        CountDownLatch secondEntered = new CountDownLatch(1), releaseSecond = new CountDownLatch(1);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            boolean secondPage = "2".equals(chain.request().url().queryParameter("page"));
            boolean thirdPage = "3".equals(chain.request().url().queryParameter("page"));
            if (secondPage) {
                secondEntered.countDown();
                try {
                    if (!releaseSecond.await(10, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(exception);
                }
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture").body(ResponseBody.create(secondPage || thirdPage ? second : first, null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            android.content.Intent intent = new android.content.Intent(app, MainActivity.class)
                .putExtra(app.getPackageName() + ".FAVORITE", true);
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                MainActivity activity = controller.get();
                InspectorV3 initial = (InspectorV3) fieldValue(activity, "inspector");
                initial.join(5000);
                assertFalse(initial.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, activity.adapter.getItemCount());

                InspectorV3.InspectorResponse response =
                    (InspectorV3.InspectorResponse) fieldValue(activity, "addDataset");
                InspectorV3 request = InspectorV3.favoriteInspector(app, null, 2, response);
                java.lang.reflect.Field inspectorField = MainActivity.class.getDeclaredField("inspector");
                inspectorField.setAccessible(true);
                inspectorField.set(activity, request);
                java.lang.reflect.Method start = MainActivity.class.getDeclaredMethod("startInspector");
                start.setAccessible(true);
                start.invoke(activity);
                assertTrue(secondEntered.await(5, TimeUnit.SECONDS));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(2, activity.adapter.getItemCount());

                if (scenario > 0) {
                    releaseSecond.countDown();
                    request.join(5000);
                    assertFalse(request.isAlive());
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    assertEquals(2, activity.adapter.getItemCount());
                }
                if (scenario == 2) {
                    InspectorV3 third = InspectorV3.favoriteInspector(app, null, 3, response);
                    inspectorField.set(activity, third);
                    start.invoke(activity);
                    third.join(5000);
                    assertFalse(third.isAlive());
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    assertEquals(3, activity.adapter.getItemCount());
                }
                if (scenario == 3) controller.pause().stop();
                OnlineFavoritePageStore.Request changed = store.beginRequest(identity, firstUrl);
                assertTrue(store.save(changed,
                    "{\"num_pages\":2,\"result\":[{\"id\":713,\"media_id\":\"1\",\"num_pages\":1}]}", 2, 200));
                store.finishRequest(changed);
                if (scenario == 3) controller.start().resume();
                releaseSecond.countDown();
                request.join(5000);
                assertFalse(request.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(0, activity.adapter.getItemCount());
                assertFalse(((SwipeRefreshLayout) activity.findViewById(R.id.refresher)).isRefreshing());
                assertEquals(1, ((InspectorV3) fieldValue(activity, "inspector")).getPage());
                android.view.View retry = activity.findViewById(R.id.content_state_action);
                assertEquals(android.view.View.VISIBLE, retry.getVisibility());
                retry.performClick();
                InspectorV3 retried = (InspectorV3) fieldValue(activity, "inspector");
                assertEquals(1, retried.getPage());
                retried.join(5000);
                assertFalse(retried.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, activity.adapter.getItemCount());
            }
        } finally {
            releaseSecond.countDown();
            store.close();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
        }
    }

    @Test public void invalidatedCachedFirstPageKeepsRetryAfterRefreshFailure() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "favorite-failed-refresh-fixture", true);
        String identity = com.theskyc.nreader.api.OnlineFavoriteClient.sessionIdentity(app);
        String url = "https://nhentai.net/api/v2/favorites?page=1";
        String oldPage = "{\"num_pages\":2,\"result\":[{\"id\":741,\"media_id\":\"1\",\"num_pages\":1}]}";
        String newPage = "{\"num_pages\":2,\"result\":[{\"id\":742,\"media_id\":\"1\",\"num_pages\":1}]}";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(app);
        store.clearAccount(identity);
        OnlineFavoritePageStore.Request seed = store.beginRequest(identity, url);
        assertTrue(store.save(seed, oldPage, 2, 100));
        store.finishRequest(seed);
        OnlineFavoritePageStore.Request older = store.beginRequest(identity, url);
        OkHttpClient previous = Global.client;
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            entered.countDown();
            try {
                if (!release.await(10, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new java.io.IOException(exception);
            }
            throw new java.io.IOException("fixture refresh failure");
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            android.content.Intent intent = new android.content.Intent(app, MainActivity.class)
                .putExtra(app.getPackageName() + ".FAVORITE", true);
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                MainActivity activity = controller.get();
                InspectorV3 request = (InspectorV3) fieldValue(activity, "inspector");
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, activity.adapter.getItemCount());
                release.countDown();
                request.join(5000);
                assertFalse(request.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Object status = fieldValue(activity, "cachedContentStatus");
                assertNotNull(status);
                java.lang.reflect.Field failed = status.getClass().getDeclaredField("refreshFailed");
                failed.setAccessible(true);
                assertTrue(failed.getBoolean(status));
                assertEquals(OnlineFavoritePageStore.NetworkPageResult.NOT_CACHED,
                    store.saveNetworkPage(older, newPage, 2, 200));
                store.finishRequest(older);
                java.lang.reflect.Method invalidate = MainActivity.class.getDeclaredMethod("removeInvalidFavoritePages");
                invalidate.setAccessible(true);
                invalidate.invoke(activity);
                assertEquals(0, activity.adapter.getItemCount());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                android.view.View retry = activity.findViewById(R.id.content_state_action);
                assertEquals(android.view.View.VISIBLE, retry.getVisibility());
                assertEquals(1, ((InspectorV3) fieldValue(activity, "inspector")).getPage());
            }
        } finally {
            release.countDown();
            store.finishRequest(older);
            store.close();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
        }
    }

    @Test public void staleDisplayedFirstPageDoesNotCancelQueuedValidRefresh() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "favorite-refresh-fixture", true);
        String identity = com.theskyc.nreader.api.OnlineFavoriteClient.sessionIdentity(app);
        String url = "https://nhentai.net/api/v2/favorites?page=1";
        String oldPage = "{\"num_pages\":2,\"result\":[{\"id\":721,\"media_id\":\"1\",\"num_pages\":1}]}";
        String newPage = "{\"num_pages\":2,\"result\":[{\"id\":722,\"media_id\":\"1\",\"num_pages\":1}]}";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(app);
        store.clearAccount(identity);
        OnlineFavoritePageStore.Request seed = store.beginRequest(identity, url);
        assertTrue(store.save(seed, oldPage, 2, 100));
        store.finishRequest(seed);
        OnlineFavoritePageStore.Request older = store.beginRequest(identity, url);
        OkHttpClient previous = Global.client;
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            entered.countDown();
            try {
                if (!release.await(10, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new java.io.IOException(exception);
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture").body(ResponseBody.create(newPage, null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            android.content.Intent intent = new android.content.Intent(app, MainActivity.class)
                .putExtra(app.getPackageName() + ".FAVORITE", true);
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                MainActivity activity = controller.get();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, activity.adapter.getItemCount());
                assertEquals(OnlineFavoritePageStore.NetworkPageResult.NOT_CACHED,
                    store.saveNetworkPage(older, newPage, 2, 200));
                store.finishRequest(older);
                release.countDown();
                InspectorV3 current = (InspectorV3) fieldValue(activity, "inspector");
                current.join(5000);
                assertFalse(current.isAlive());
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertSame(current, fieldValue(activity, "inspector"));
                java.lang.reflect.Field dataset = activity.adapter.getClass().getDeclaredField("mDataset");
                dataset.setAccessible(true);
                java.util.List<?> displayed = (java.util.List<?>) dataset.get(activity.adapter);
                assertEquals(1, displayed.size());
                assertEquals(722, ((com.theskyc.nreader.api.SimpleGallery) displayed.get(0)).getId());
                assertFalse(((SwipeRefreshLayout) activity.findViewById(R.id.refresher)).isRefreshing());
            }
        } finally {
            release.countDown();
            store.finishRequest(older);
            store.close();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
        }
    }

    @Test public void switchingIdentityDuringBlacklistLoadStartsNewLoad() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        app.getSharedPreferences("Settings", 0).edit()
            .putBoolean(app.getString(R.string.preference_key_use_account_tag), true).commit();
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "first-fixture", true);
        com.theskyc.nreader.settings.Login.updateUser(null);
        OkHttpClient previous = Global.client;
        CountDownLatch firstEntered = new CountDownLatch(1), release = new CountDownLatch(1);
        CountDownLatch secondEntered = new CountDownLatch(1), galleryEntered = new CountDownLatch(1);
        AtomicInteger blacklistCalls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            boolean blacklist = chain.request().url().encodedPath().endsWith("/blacklist");
            int number = blacklist ? blacklistCalls.incrementAndGet() : 0;
            if (number == 1) {
                firstEntered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(exception);
                }
            } else if (blacklist) secondEntered.countDown();
            else galleryEntered.countDown();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(number == 1 ? 500 : 200).message("fixture")
                .body(ResponseBody.create(blacklist ? "{\"count\":0,\"tags\":[]}"
                    : "{\"num_pages\":1,\"result\":[]}", null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                assertTrue(firstEntered.await(5, TimeUnit.SECONDS));
                AuthStore.saveApiKey(app, "second-fixture", true);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                release.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (galleryEntered.getCount() != 0 && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.yield();
                }
                assertEquals(0, secondEntered.getCount());
                assertEquals(0, galleryEntered.getCount());
            }
        } finally {
            release.countDown();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
            com.theskyc.nreader.settings.Login.updateUser(null);
            app.getSharedPreferences("Settings", 0).edit()
                .remove(app.getString(R.string.preference_key_use_account_tag)).commit();
            com.theskyc.nreader.settings.Login.initLogin(app);
        }
    }

    @Test public void changedBlacklistReplacesInFlightFeed() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        app.getSharedPreferences("Settings", 0).edit()
            .putBoolean(app.getString(R.string.preference_key_use_account_tag), true).commit();
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "revision-fixture", true);
        com.theskyc.nreader.settings.Login.initLogin(app);
        OkHttpClient previous = Global.client;
        CountDownLatch firstEntered = new CountDownLatch(1), release = new CountDownLatch(1);
        CountDownLatch secondEntered = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            int number = calls.incrementAndGet();
            if (number == 1) {
                firstEntered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(exception);
                }
            } else secondEntered.countDown();
            String body = "{\"num_pages\":1,\"result\":[{\"id\":" + number
                + ",\"media_id\":\"1\",\"num_pages\":1}]}";
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture").body(ResponseBody.create(body, null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            String identity = AuthStore.activeIdentity(app);
            long revision = com.theskyc.nreader.settings.Login.beginOnlineTagsLoad(app, identity);
            assertTrue(com.theskyc.nreader.settings.Login.replaceOnlineTags(app, identity, revision,
                java.util.Collections.emptyList()));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                assertTrue(firstEntered.await(5, TimeUnit.SECONDS));
                revision = com.theskyc.nreader.settings.Login.beginOnlineTagsLoad(app, identity);
                assertTrue(com.theskyc.nreader.settings.Login.replaceOnlineTags(app, identity, revision,
                    java.util.Collections.emptyList()));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(secondEntered.await(5, TimeUnit.SECONDS));
                release.countDown();
            }
        } finally {
            release.countDown();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
            com.theskyc.nreader.settings.Login.updateUser(null);
            app.getSharedPreferences("Settings", 0).edit()
                .remove(app.getString(R.string.preference_key_use_account_tag)).commit();
            com.theskyc.nreader.settings.Login.initLogin(app);
        }
    }

    @Test public void removingCredentialsDuringBlacklistLoadResumesFeed() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        app.getSharedPreferences("Settings", 0).edit()
            .putBoolean(app.getString(R.string.preference_key_use_account_tag), true).commit();
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "removed-fixture", true);
        com.theskyc.nreader.settings.Login.updateUser(null);
        OkHttpClient previous = Global.client;
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1), gallery = new CountDownLatch(1);
        AtomicInteger blacklistCalls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            boolean blacklist = chain.request().url().encodedPath().endsWith("/blacklist");
            if (blacklist) {
                blacklistCalls.incrementAndGet();
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(exception);
                }
            } else gallery.countDown();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(blacklist ? 500 : 200).message("fixture")
                .body(ResponseBody.create(blacklist ? "{}" : "{\"num_pages\":1,\"result\":[]}", null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                java.lang.reflect.Method start = MainActivity.class.getDeclaredMethod("startInspector");
                start.setAccessible(true);
                start.invoke(controller.get());
                assertEquals(1, blacklistCalls.get());
                AuthStore.clear(app);
                release.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (gallery.getCount() != 0 && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.yield();
                }
                assertEquals(0, gallery.getCount());
            }
        } finally {
            release.countDown();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
            com.theskyc.nreader.settings.Login.updateUser(null);
            app.getSharedPreferences("Settings", 0).edit()
                .remove(app.getString(R.string.preference_key_use_account_tag)).commit();
            com.theskyc.nreader.settings.Login.initLogin(app);
        }
    }

    @Test public void queuedOldResultCannotReplaceNewRequestData() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        SearchPageStore searchPageStore = SearchPageStore.open(app);
        try {
            searchPageStore.clearAll();
        } finally {
            searchPageStore.close();
        }
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        OkHttpClient previous = Global.client;
        CountDownLatch firstEntered = new CountDownLatch(1), firstRelease = new CountDownLatch(1);
        CountDownLatch secondEntered = new CountDownLatch(1);
        CountDownLatch secondRelease = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            int number = calls.incrementAndGet();
            if (number == 1 || number == 2) {
                (number == 1 ? firstEntered : secondEntered).countDown();
                try {
                    if (!(number == 1 ? firstRelease : secondRelease).await(5, TimeUnit.SECONDS))
                        throw new java.io.IOException("fixture timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(exception);
                }
            }
            String body = "{\"num_pages\":1,\"result\":[{\"id\":" + number
                + ",\"media_id\":\"1\",\"num_pages\":1}]}";
            Response response = new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture").body(ResponseBody.create(body, null)).build();
            return response;
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                MainActivity activity = controller.get();
                assertTrue(firstEntered.await(5, TimeUnit.SECONDS));
                java.lang.reflect.Field field = MainActivity.class.getDeclaredField("inspector");
                field.setAccessible(true);
                InspectorV3 first = (InspectorV3) field.get(activity);
                firstRelease.countDown();
                first.join(5000);
                assertFalse(first.isAlive());
                InspectorV3 second = first.cloneInspector(activity, first.getResponse());
                second.setPage(first.getPage() + 1);
                field.set(activity, second);
                java.lang.reflect.Method start = MainActivity.class.getDeclaredMethod("startInspector");
                start.setAccessible(true);
                start.invoke(activity);
                assertTrue(secondEntered.await(5, TimeUnit.SECONDS));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(0, activity.adapter.getItemCount());
                secondRelease.countDown();
                second.join(5000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, activity.adapter.getItemCount());
            }
        } finally {
            firstRelease.countDown();
            secondRelease.countDown();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
        }
    }

    @Test public void expiredSessionFallsBackToGuestFeedAndOffersSignIn() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        app.getSharedPreferences("Settings", 0).edit()
            .putBoolean(app.getString(R.string.preference_key_use_account_tag), true).commit();
        Global.initFromShared(app);
        assertTrue(AuthSessionStore.replace(app, AuthSessionStore.tokenCookies("access-fixture", "refresh-fixture"), null));
        app.getSharedPreferences("Auth", 0).edit().putBoolean("session_rejected", true).commit();
        com.theskyc.nreader.settings.Login.initLogin(app);
        OkHttpClient previous = Global.client;
        AtomicInteger blacklistRequests = new AtomicInteger(), galleryRequests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            if (chain.request().url().encodedPath().endsWith("/blacklist")) {
                blacklistRequests.incrementAndGet();
                throw new java.io.IOException("Guest fallback must not load the blacklist");
            }
            galleryRequests.incrementAndGet();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture")
                .body(ResponseBody.create("{\"num_pages\":1,\"result\":[{\"id\":42,\"media_id\":\"1\",\"num_pages\":1}]}", null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                MainActivity activity = controller.get();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (galleryRequests.get() == 0 && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.yield();
                }
                assertEquals(android.view.View.GONE, activity.findViewById(R.id.account_notice_slot).getVisibility());
                android.view.View content = activity.findViewById(R.id.account_recovery_indicator);
                assertEquals(android.view.View.VISIBLE, content.getVisibility());
                android.view.View panel = content.findViewById(R.id.account_recovery_panel);
                assertEquals(android.view.View.GONE, panel.getVisibility());
                assertTrue(content.findViewById(R.id.account_recovery_pill).performClick());
                assertEquals(android.view.View.VISIBLE, panel.getVisibility());
                assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
                android.widget.TextView message = FeedbackTestSupport.findText(content,
                    activity.getString(R.string.online_blacklist_session_expired));
                android.widget.Button action = FeedbackTestSupport.findButton(content,
                    activity.getString(R.string.account_sign_in));
                assertNotNull(message);
                assertNotNull(action);
                assertEquals(activity.getString(R.string.online_blacklist_session_expired), message.getText().toString());
                assertEquals(activity.getString(R.string.account_sign_in), action.getText().toString());
                assertEquals(0, blacklistRequests.get());
                assertTrue(galleryRequests.get() > 0);
                action.performClick();
                assertEquals(AccountLoginActivity.class.getName(),
                    Shadows.shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
            }
        } finally {
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthSessionStore.clear(app);
            AuthStore.clear(app);
            com.theskyc.nreader.settings.Login.updateUser(null);
            app.getSharedPreferences("Settings", 0).edit()
                .remove(app.getString(R.string.preference_key_use_account_tag)).commit();
            com.theskyc.nreader.settings.Login.initLogin(app);
        }
    }

    @Test public void failedBlacklistBlocksFeedAndRetryLoadsIt() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        app.getSharedPreferences("Settings", 0).edit()
            .putBoolean(app.getString(R.string.preference_key_use_account_tag), true).commit();
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "retry-fixture", true);
        com.theskyc.nreader.settings.Login.updateUser(null);
        OkHttpClient previous = Global.client;
        AtomicInteger blacklistCalls = new AtomicInteger(), galleryCalls = new AtomicInteger();
        CountDownLatch first = new CountDownLatch(1), gallery = new CountDownLatch(1);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            boolean blacklist = chain.request().url().encodedPath().endsWith("/blacklist");
            int count = blacklist ? blacklistCalls.incrementAndGet() : galleryCalls.incrementAndGet();
            if (blacklist && count == 1) first.countDown();
            if (!blacklist) gallery.countDown();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(blacklist && count == 1 ? 500 : 200).message("fixture")
                .body(ResponseBody.create(blacklist ? "{\"count\":0,\"tags\":[]}"
                    : "{\"num_pages\":1,\"result\":[]}", null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                assertTrue(first.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                SwipeRefreshLayout refresh = controller.get().findViewById(R.id.refresher);
                while (refresh.isRefreshing() && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.yield();
                }
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertFalse(refresh.isRefreshing());
                assertEquals(0, galleryCalls.get());
                android.view.View retry = controller.get().findViewById(R.id.content_state_action);
                assertNotNull(retry);
                assertEquals(android.view.View.VISIBLE, retry.getVisibility());
                retry.performClick();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (gallery.getCount() != 0 && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.yield();
                }
                assertEquals(0, gallery.getCount());
                assertTrue(blacklistCalls.get() >= 2);
            }
        } finally {
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
            com.theskyc.nreader.settings.Login.updateUser(null);
            app.getSharedPreferences("Settings", 0).edit()
                .remove(app.getString(R.string.preference_key_use_account_tag)).commit();
            com.theskyc.nreader.settings.Login.initLogin(app);
        }
    }

    @Test public void coldStartWaitsForBlacklistBeforeGalleryRequest() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        app.getSharedPreferences("Settings", 0).edit()
            .putBoolean(app.getString(R.string.preference_key_use_account_tag), true).commit();
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "cold-start-fixture", true);
        com.theskyc.nreader.settings.Login.updateUser(null);
        OkHttpClient previous = Global.client;
        CountDownLatch blacklistEntered = new CountDownLatch(1), release = new CountDownLatch(1);
        CountDownLatch galleryEntered = new CountDownLatch(1);
        AtomicInteger galleryCalls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            String path = chain.request().url().encodedPath();
            if (path.endsWith("/blacklist")) {
                blacklistEntered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(exception);
                }
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                    .message("fixture").body(ResponseBody.create("{\"count\":0,\"tags\":[]}", null)).build();
            }
            galleryCalls.incrementAndGet();
            galleryEntered.countDown();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                .message("fixture").body(ResponseBody.create("{\"num_pages\":1,\"result\":[]}", null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                assertTrue(blacklistEntered.await(5, TimeUnit.SECONDS));
                assertEquals(0, galleryCalls.get());
                release.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (galleryEntered.getCount() != 0 && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.yield();
                }
                assertEquals(0, galleryEntered.getCount());
            }
        } finally {
            release.countDown();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
            AuthStore.clear(app);
            com.theskyc.nreader.settings.Login.updateUser(null);
            app.getSharedPreferences("Settings", 0).edit()
                .remove(app.getString(R.string.preference_key_use_account_tag)).commit();
            com.theskyc.nreader.settings.Login.initLogin(app);
        }
    }

    @Test public void oldCompletionDoesNotStopNewRequestSpinner() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        OkHttpClient previous = Global.client;
        CountDownLatch firstEntered = new CountDownLatch(1), firstRelease = new CountDownLatch(1);
        CountDownLatch secondEntered = new CountDownLatch(1), secondRelease = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            int number = calls.incrementAndGet();
            CountDownLatch entered = number == 1 ? firstEntered : secondEntered;
            CountDownLatch release = number == 1 ? firstRelease : secondRelease;
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new java.io.IOException(exception);
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture").body(ResponseBody.create("{\"num_pages\":1,\"result\":[]}", null)).build();
        }).build();
        java.lang.reflect.Field firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        boolean oldFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (org.robolectric.android.controller.ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
                MainActivity activity = controller.get();
                assertTrue(firstEntered.await(5, TimeUnit.SECONDS));
                java.lang.reflect.Field field = MainActivity.class.getDeclaredField("inspector");
                field.setAccessible(true);
                InspectorV3 first = (InspectorV3) field.get(activity);
                InspectorV3 second = first.cloneInspector(activity, first.getResponse());
                second.setPage(2);
                field.set(activity, second);
                java.lang.reflect.Method start = MainActivity.class.getDeclaredMethod("startInspector");
                start.setAccessible(true);
                start.invoke(activity);
                assertTrue(secondEntered.await(5, TimeUnit.SECONDS));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                SwipeRefreshLayout refresh = activity.findViewById(R.id.refresher);
                assertTrue(refresh.isRefreshing());
                firstRelease.countDown();
                first.join(5000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(refresh.isRefreshing());
                secondRelease.countDown();
                second.join(5000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertFalse(refresh.isRefreshing());
            }
        } finally {
            firstRelease.countDown();
            secondRelease.countDown();
            Global.client = previous;
            firstTime.setBoolean(null, oldFirstTime);
        }
    }
}
