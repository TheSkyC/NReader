package com.theskyc.nreader;

import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Looper;
import android.view.View;

import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.settings.AccountRuntimeTestScope;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class MainActivityTagBrowseBlacklistTest {
    @Rule public final AccountRuntimeTestScope accountRuntimeScope = new AccountRuntimeTestScope();

    private static final Tag BROWSED_TAG = new Tag("fixture browse", 10, 51004, TagType.TAG, TagStatus.DEFAULT);
    private static final String EMPTY_SEARCH = "{\"num_pages\":1,\"result\":[]}";
    private Application app;
    private DatabaseHelper database;
    private OkHttpClient previousClient;
    private boolean previousFirstTime;

    @Before public void enableAccountTags() {
        app = RuntimeEnvironment.getApplication();
        previousClient = Global.client;
        previousFirstTime = ReflectionHelpers.getStaticField(MainActivity.class, "firstTime");
        ReflectionHelpers.setStaticField(MainActivity.class, "firstTime", false);
        SharedPreferences settings = app.getSharedPreferences("Settings", 0);
        settings.edit().putBoolean(app.getString(R.string.preference_key_use_account_tag), true).commit();
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "tag-browse-fixture-one", true);
        database = new DatabaseHelper(app);
        database.getWritableDatabase();
        Queries.TagTable.insert(BROWSED_TAG);
    }

    @After public void resetSettings() {
        Global.client = previousClient;
        ReflectionHelpers.setStaticField(MainActivity.class, "firstTime", previousFirstTime);
        AuthStore.clear(app);
        Login.updateUser(null);
        app.getSharedPreferences("Settings", 0).edit()
            .remove(app.getString(R.string.preference_key_use_account_tag)).commit();
        Global.initFromShared(app);
        if (database != null) database.close();
        Queries.setDb(null);
    }

    @Test public void liveTagLinkWaitsForTheActiveAccountsBlacklist() throws Exception {
        CountDownLatch firstLoad = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicInteger blacklistCalls = new AtomicInteger();
        AtomicReference<HttpUrl> search = new AtomicReference<>();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            Request request = chain.request();
            String path = request.url().encodedPath();
            if (path.endsWith("/blacklist")) {
                if (blacklistCalls.incrementAndGet() == 1) {
                    firstLoad.countDown();
                    try {
                        if (!releaseFirst.await(5, TimeUnit.SECONDS)) throw new IOException("Fixture timed out");
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IOException(exception);
                    }
                    return response(request, 200, blacklist("old account"));
                }
                return response(request, 200, blacklist("current account"));
            }
            if (path.endsWith("/search")) {
                search.compareAndSet(null, request.url());
                return response(request, 200, EMPTY_SEARCH);
            }
            throw new IOException("Unexpected request");
        }).build();

        Intent link = new Intent(Intent.ACTION_VIEW, Uri.parse("https://nhentai.net/tag/fixture%20browse/popular-week"));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, link).setup()) {
            assertTrue(firstLoad.await(5, TimeUnit.SECONDS));
            InspectorV3 pending = ReflectionHelpers.getField(controller.get(), "inspector");
            assertEquals(Thread.State.NEW, pending.getState());
            assertNull(search.get());
            pending.setPage(3);

            AuthStore.saveApiKey(app, "tag-browse-fixture-two", true);
            releaseFirst.countDown();
            await(() -> search.get() != null);

            assertEquals(2, blacklistCalls.get());
            HttpUrl url = search.get();
            assertEquals("3", url.queryParameter("page"));
            assertEquals("popular-week", url.queryParameter("sort"));
            String terms = url.queryParameter("query");
            assertTrue(terms.contains("tag:\"fixture browse\""));
            assertTrue(terms.contains("-tag:\"current account\""));
            assertFalse(terms.contains("old account"));
        } finally {
            releaseFirst.countDown();
        }
    }

    @Test public void failedBlacklistLoadAllowsRetryAndExplicitFallback() throws Exception {
        AtomicInteger blacklistCalls = new AtomicInteger();
        AtomicReference<HttpUrl> search = new AtomicReference<>();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            Request request = chain.request();
            String path = request.url().encodedPath();
            if (path.endsWith("/blacklist")) {
                blacklistCalls.incrementAndGet();
                return response(request, 500, "{}");
            }
            if (path.endsWith("/tagged")) {
                search.compareAndSet(null, request.url());
                return response(request, 200, EMPTY_SEARCH);
            }
            throw new IOException("Unexpected request");
        }).build();

        String packageName = app.getPackageName();
        Intent browse = new Intent().putExtra(packageName + ".ISBYTAG", true)
            .putExtra(packageName + ".TAG", BROWSED_TAG);
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, browse).setup()) {
            MainActivity activity = controller.get();
            View retry = activity.findViewById(R.id.content_state_action);
            await(() -> retry.isShown());
            assertNull(search.get());
            assertTrue(retry.performClick());
            await(() -> blacklistCalls.get() == 2 && retry.isShown());
            assertNull(search.get());
            View fallback = ReflectionHelpers.getField(activity, "accountNoticeAction");
            assertTrue(fallback.isShown());
            assertTrue(fallback.performClick());
            await(() -> search.get() != null);

            assertEquals(2, blacklistCalls.get());
            assertEquals("51004", search.get().queryParameter("tag_id"));
            InspectorV3 request = ReflectionHelpers.getField(activity, "inspector");
            assertFalse(request.hasCurrentAccountTagScope());
        }
    }

    @Test public void coldTagLinkRecognizesAConflictForATagLearnedFromTheBlacklist() throws Exception {
        AtomicInteger searches = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            Request request = chain.request();
            String path = request.url().encodedPath();
            if (path.endsWith("/blacklist")) return response(request, 200, blacklist("newly learned"));
            if (path.endsWith("/search") || path.endsWith("/tagged")) searches.incrementAndGet();
            throw new IOException("Unexpected request");
        }).build();

        Intent link = new Intent(Intent.ACTION_VIEW, Uri.parse("https://nhentai.net/tag/newly%20learned"));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, link).setup()) {
            MainActivity activity = controller.get();
            await(() -> "tag-search-conflict".equals(ReflectionHelpers.getField(activity, "accountNoticeKey")));
            assertEquals(0, searches.get());
            View edit = ReflectionHelpers.getField(activity, "accountNoticeAction");
            assertTrue(edit.performClick());
            Intent editor = Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(SearchActivity.class.getName(), editor.getComponent().getClassName());
        }
    }

    @Test public void savedTagBrowseDoesNotWaitForTheOnlineBlacklist() throws Exception {
        AtomicInteger blacklistCalls = new AtomicInteger();
        AtomicReference<HttpUrl> search = new AtomicReference<>();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            Request request = chain.request();
            String path = request.url().encodedPath();
            if (path.endsWith("/blacklist")) {
                blacklistCalls.incrementAndGet();
                return response(request, 500, "{}");
            }
            if (path.endsWith("/tagged")) {
                search.compareAndSet(null, request.url());
                return response(request, 200, EMPTY_SEARCH);
            }
            throw new IOException("Unexpected request");
        }).build();

        InspectorV3 saved = InspectorV3.savedTagInspector(app, BROWSED_TAG, 2, SortType.POPULAR_WEEKLY, null);
        String packageName = app.getPackageName();
        Intent bookmark = new Intent().putExtra(packageName + ".BYBOOKMARK", true)
            .putExtra(packageName + ".INSPECTOR", saved);
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, bookmark).setup()) {
            await(() -> search.get() != null);
            assertEquals(0, blacklistCalls.get());
            assertEquals("51004", search.get().queryParameter("tag_id"));
            assertEquals("2", search.get().queryParameter("page"));
        }
    }

    @Test public void editedTagSearchKeepsItsTitleAndCanAdvancePastAnEmptyCandidatePage() throws Exception {
        app.getSharedPreferences("Settings", 0).edit()
            .putBoolean(app.getString(R.string.key_infinite_scroll_main), true).commit();
        Global.initFromShared(app);
        AtomicReference<HttpUrl> search = new AtomicReference<>();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            Request request = chain.request();
            if (!request.url().encodedPath().endsWith("/search")) throw new IOException("Unexpected request");
            search.set(request.url());
            String tagIds = "2".equals(request.url().queryParameter("page")) ? "[51004]" : "[51005]";
            String result = "{\"num_pages\":2,\"result\":[{\"id\":101,\"media_id\":\"fixture\","
                + "\"english_title\":\"fixture browse\",\"tag_ids\":" + tagIds + ",\"num_pages\":1}]}";
            return response(request, 200, result);
        }).build();

        String prefix = app.getPackageName();
        Tag selected = new Tag(BROWSED_TAG.getName(), 10, BROWSED_TAG.getId(), TagType.TAG, TagStatus.ACCEPTED);
        Intent browse = new Intent().putExtra(prefix + ".SEARCHMODE", true)
            .putExtra(prefix + SearchActivity.SEARCH_SUBMITTED_EXTRA, true)
            .putExtra(prefix + SearchActivity.EXACT_TAG_ID_EXTRA, selected.getId())
            .putExtra(prefix + ".QUERY", "123").putExtra(prefix + ".ADVANCED", true)
            .putParcelableArrayListExtra(prefix + ".TAGS", new java.util.ArrayList<>(java.util.List.of(selected)));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, browse).setup()) {
            MainActivity activity = controller.get();
            View pageSwitcher = activity.findViewById(R.id.page_switcher);
            await(pageSwitcher::isShown);
            assertEquals(0, activity.adapter.getItemCount());
            assertEquals(BROWSED_TAG.getName(), activity.getSupportActionBar().getTitle());
            assertTrue(search.get().queryParameter("query").startsWith("123"));
            assertTrue(activity.findViewById(R.id.next).performClick());
            await(() -> activity.adapter.getItemCount() == 1);
            assertEquals("2", search.get().queryParameter("page"));
        } finally {
            app.getSharedPreferences("Settings", 0).edit()
                .remove(app.getString(R.string.key_infinite_scroll_main)).commit();
        }
    }

    private static void await(BooleanSupplier ready) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (ready.getAsBoolean()) return;
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        assertTrue("Expected state did not arrive", ready.getAsBoolean());
    }

    private static String blacklist(String name) {
        return "{\"count\":1,\"tags\":[{\"id\":51005,\"count\":3,\"type\":\"tag\",\"name\":\"" + name + "\"}]}";
    }

    private static Response response(Request request, int code, String body) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(code).message("fixture").body(ResponseBody.create(body, null)).build();
    }
}
