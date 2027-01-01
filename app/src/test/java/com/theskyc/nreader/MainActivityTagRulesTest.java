package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Looper;
import android.view.MenuItem;
import android.view.View;

import androidx.appcompat.widget.PopupMenu;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.navigation.NavigationView;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.database.BlockingRules;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagRuleEdits;
import com.theskyc.nreader.components.views.ContextActionSheet;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class MainActivityTagRulesTest {
    private final BlockingQueue<HttpUrl> requests = new LinkedBlockingQueue<>();
    private final Tag tag = new Tag("rule-fixture", 50, 500_001, TagType.TAG, TagStatus.DEFAULT);
    private DatabaseHelper helper;
    private SQLiteDatabase database;
    private Field firstTime;
    private boolean previousFirstTime;
    private OkHttpClient previousClient;
    private Application application;

    @Before public void setUp() throws Exception {
        application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        Login.initLogin(application);
        firstTime = MainActivity.class.getDeclaredField("firstTime");
        firstTime.setAccessible(true);
        previousFirstTime = firstTime.getBoolean(null);
        firstTime.setBoolean(null, false);
        previousClient = Global.client;
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.add(chain.request().url());
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture")
                .body(ResponseBody.create("{\"num_pages\":1,\"result\":[]}", null)).build();
        }).build();
        helper = new DatabaseHelper(application);
        database = helper.getWritableDatabase();
        Queries.TagTable.insert(tag);
    }

    @After public void tearDown() throws Exception {
        Global.client = previousClient;
        firstTime.setBoolean(null, previousFirstTime);
        helper.close();
    }

    @Test public void homeRefreshesAfterReturningBeforeQueuedRuleCommits() {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            await(() -> requests.stream().anyMatch(url -> url.encodedPath().endsWith("/galleries")));
            NavigationView navigation = home.findViewById(R.id.nav_view);
            MenuItem editor = navigation.getMenu().findItem(R.id.tag_manager);
            assertTrue(home.onNavigationItemSelected(editor));
            controller.pause();
            AtomicReference<TagRuleEdits.Result> committed = new AtomicReference<>();
            database.beginTransactionNonExclusive();
            try {
                TagRuleEdits.cycle(tag, true, committed::set);
                controller.resume();
                assertEquals(TagStatus.DEFAULT, Queries.TagTable.getStatus(tag));
                assertNull(committed.get());
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
            await(() -> committed.get() != null);
            assertEquals(TagRuleEdits.Outcome.SAVED, committed.get().outcome);
            await(() -> requests.stream().map(url -> url.queryParameter("query")).filter(java.util.Objects::nonNull)
                .anyMatch(query -> tag.toQueryTag(TagStatus.ACCEPTED).equals(query.trim())));
        }
    }

    @Test public void browsingWithSavedAvoidedRuleKeepsTagIdOnNextPage() throws Exception {
        application.getSharedPreferences("Settings", 0).edit()
            .putBoolean(application.getString(R.string.key_ignore_tags), true).apply();
        Global.initFromShared(application);
        tag.setStatus(TagStatus.AVOIDED);
        assertEquals(1, Queries.TagTable.updateTag(tag));
        tag.setStatus(TagStatus.DEFAULT);
        String appId = application.getPackageName();
        Intent launch = new Intent(application, MainActivity.class)
            .putExtra(appId + ".ISBYTAG", true).putExtra(appId + ".TAG", tag);
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, launch).setup()) {
            MainActivity activity = controller.get();
            await(() -> !requests.isEmpty());
            Field request = MainActivity.class.getDeclaredField("inspector");
            request.setAccessible(true);
            InspectorV3 inspector = (InspectorV3) request.get(activity);
            inspector.setPage(2);
            HttpUrl pageUrl = HttpUrl.get(inspector.getUrl());
            assertEquals("/api/v2/galleries/tagged", pageUrl.encodedPath());
            assertEquals(Integer.toString(tag.getId()), pageUrl.queryParameter("tag_id"));
            assertEquals("2", pageUrl.queryParameter("page"));
            assertNull(pageUrl.queryParameter("query"));
            assertEquals(TagStatus.AVOIDED, Queries.TagTable.getStatus(tag));
        }
    }

    @Test public void tagResultsSearchKeepsTypedTagAndSortInTheEditorAndSubmission() {
        Tag artist = new Tag("translated", 50, 500_003, TagType.ARTIST, TagStatus.DEFAULT);
        Queries.TagTable.insert(artist);
        Intent launch = new Intent(application, MainActivity.class)
            .setData(Uri.parse("https://nhentai.net/artist/translated/popular-week/"));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, launch).setup()) {
            MainActivity activity = controller.get();
            String appId = activity.getPackageName();
            PopupMenu menu = new PopupMenu(activity, activity.findViewById(R.id.toolbar));
            activity.onCreateOptionsMenu(menu.getMenu());
            assertTrue(activity.onOptionsItemSelected(menu.getMenu().findItem(R.id.search)));
            Intent edit = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(edit);
            assertTrue(edit.getBooleanExtra(appId + SearchActivity.FOCUS_SEARCH_EXTRA, false));

            try (ActivityController<SearchActivity> editor = Robolectric.buildActivity(SearchActivity.class, edit).setup()) {
                SearchActivity search = editor.get();
                ChipGroup selected = search.findViewById(R.id.search_selected_filters);
                assertEquals(1, selected.getChildCount());
                Chip included = (Chip) selected.getChildAt(0);
                assertTrue(included.getText().toString().contains(artist.getName()));
                assertTrue(included.isCloseIconVisible());

                await(() -> search.findViewById(R.id.search_submit).isEnabled());
                search.setQuery("fixture keyword", true);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Intent submitted = Shadows.shadowOf(search).getNextStartedActivity();
                assertNotNull(submitted);
                assertEquals("fixture keyword", submitted.getStringExtra(appId + ".QUERY"));
                assertEquals(SortType.POPULAR_WEEKLY.getUrlAddition(),
                    submitted.getStringExtra(appId + SearchActivity.SORT_EXTRA));
                ArrayList<Tag> tags = submitted.getParcelableArrayListExtra(appId + ".TAGS");
                assertNotNull(tags);
                assertEquals(1, tags.size());
                assertEquals(artist.getId(), tags.get(0).getId());
                assertEquals(artist.getType(), tags.get(0).getType());
                assertEquals(TagStatus.ACCEPTED, tags.get(0).getStatus());
            }
        }
    }

    @Test public void liveTagBrowseRefreshesWhenAnInheritedExclusionBecomesABlur() throws Exception {
        application.getSharedPreferences("Settings", 0).edit()
            .putBoolean(application.getString(R.string.key_ignore_tags), false).commit();
        Global.initFromShared(application);
        Tag excluded = new Tag("other-rule", 50, 500_002, TagType.TAG, TagStatus.AVOIDED);
        Queries.TagTable.insert(excluded);
        assertEquals(1, Queries.TagTable.updateTag(excluded));
        Intent launch = new Intent(application, MainActivity.class)
            .setData(Uri.parse("https://nhentai.net/tag/rule-fixture/"));
        Field request = MainActivity.class.getDeclaredField("inspector");
        request.setAccessible(true);
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, launch).setup()) {
            MainActivity activity = controller.get();
            InspectorV3 initial = (InspectorV3) request.get(activity);
            assertTrue(initial.excludesTag(excluded));
            AtomicReference<TagRuleEdits.Result> edit = new AtomicReference<>();
            TagRuleEdits.setBlockingTag(excluded, BlockingRules.Action.BLUR, edit::set);
            await(() -> edit.get() != null);
            assertEquals(TagRuleEdits.Outcome.SAVED, edit.get().outcome);
            await(() -> requests.size() >= 2);
            InspectorV3 refreshed = (InspectorV3) request.get(activity);
            assertFalse(refreshed.excludesTag(excluded));
            assertEquals(Integer.toString(tag.getId()), HttpUrl.get(refreshed.getUrl()).queryParameter("tag_id"));
        }
    }

    @Test public void typedLinkMenuShowsAndEditsOnlyTheOpenedTagPreference() {
        Tag unrelated = new Tag("other-rule", 50, 500_000, TagType.TAG, TagStatus.ACCEPTED);
        Tag artist = new Tag(tag.getName(), 50, 500_003, TagType.ARTIST, TagStatus.DEFAULT);
        Queries.TagTable.insert(unrelated);
        Queries.TagTable.insert(artist);
        assertEquals(1, Queries.TagTable.updateTag(unrelated));
        application.getSharedPreferences("Settings", 0).edit()
            .putBoolean(application.getString(R.string.key_ignore_tags), false).commit();
        Global.initFromShared(application);
        Intent launch = new Intent(application, MainActivity.class)
            .setData(Uri.parse("https://nhentai.net/artist/rule-fixture/"));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, launch).setup()) {
            MainActivity activity = controller.get();
            PopupMenu menu = new PopupMenu(activity, activity.findViewById(R.id.toolbar));
            activity.onCreateOptionsMenu(menu.getMenu());
            MenuItem edit = menu.getMenu().findItem(R.id.tag_manager);
            assertTrue(edit.isVisible());
            assertNull(edit.getIcon());
            assertEquals(activity.getString(R.string.update_tag_status), edit.getTitle());
            assertTrue(activity.onOptionsItemSelected(edit));

            ContextActionSheet sheet = (ContextActionSheet) ShadowDialog.getLatestDialog();
            MaterialButton defaults = findRuleChoice(sheet, R.string.tag_preference_default);
            MaterialButton accept = findRuleChoice(sheet, R.string.tag_preference_accept);
            MaterialButton ignore = findRuleChoice(sheet, R.string.tag_preference_ignore);
            await(defaults::isEnabled);
            assertTrue(defaults.isChecked());
            assertFalse(accept.isChecked());
            assertFalse(ignore.isChecked());
            assertEquals(TagStatus.DEFAULT, Queries.TagTable.getStatus(artist));

            assertTrue(ignore.performClick());
            await(ignore::isChecked);
            assertFalse(defaults.isChecked());
            assertEquals(TagStatus.AVOIDED, Queries.TagTable.getStatus(artist));

            assertTrue(defaults.performClick());
            await(defaults::isChecked);
            assertEquals(TagStatus.DEFAULT, Queries.TagTable.getStatus(artist));
            assertEquals(TagStatus.ACCEPTED, Queries.TagTable.getStatus(unrelated));
            assertEquals(TagStatus.DEFAULT, Queries.TagTable.getStatus(tag));
            sheet.dismiss();
        }
    }

    private static MaterialButton findRuleChoice(ContextActionSheet sheet, int label) {
        ArrayList<View> matches = new ArrayList<>();
        sheet.findViewById(R.id.sheet_actions).findViewsWithText(matches,
            sheet.getContext().getString(label), View.FIND_VIEWS_WITH_TEXT);
        assertEquals(1, matches.size());
        return (MaterialButton) matches.get(0);
    }

    @Test public void unfilteredBookmarkKeepsItsSavedPageUntilRulesChange() {
        String appId = application.getPackageName();
        InspectorV3 saved = InspectorV3.basicInspector(application, 3, null);
        Intent launch = new Intent(application, MainActivity.class)
            .putExtra(appId + ".BYBOOKMARK", true).putExtra(appId + ".INSPECTOR", saved);
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, launch).setup()) {
            await(() -> !requests.isEmpty());
            assertEquals("3", requests.element().queryParameter("page"));
        }
    }

    private static Object value(Field field, MainActivity activity) {
        try {
            return field.get(activity);
        } catch (IllegalAccessException error) {
            throw new AssertionError(error);
        }
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.yield();
        }
        assertTrue("Timed out waiting for the activity to load tag rules", condition.getAsBoolean());
    }
}
