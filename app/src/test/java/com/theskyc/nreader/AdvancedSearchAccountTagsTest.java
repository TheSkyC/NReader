package com.theskyc.nreader;

import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.os.Binder;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcel;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.search.SearchBar;
import com.google.android.material.search.SearchView;
import com.theskyc.nreader.adapters.HistoryAdapter;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.components.Ranges;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.ApiRequestType;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.SearchHistoryStore;
import com.theskyc.nreader.async.database.SearchPlanStore;
import com.theskyc.nreader.components.classes.SearchHistoryEntry;
import com.theskyc.nreader.components.widgets.ChipTag;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Database;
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
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class AdvancedSearchAccountTagsTest {
    private static final int MANUAL_ID = 58001;
    private static final int AUTOMATIC_ID = 58002;
    private final List<String> queries = Collections.synchronizedList(new ArrayList<>());
    private final List<String> paths = Collections.synchronizedList(new ArrayList<>());
    private final List<String> requestedTagIds = Collections.synchronizedList(new ArrayList<>());
    private Application app;
    private DatabaseHelper database;
    private OkHttpClient previousClient;
    private boolean firstTime;
    private SharedPreferences settings;
    private String setting;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        Queries.setDb(null);
        app.deleteDatabase("Entries.db");
        ReflectionHelpers.callStaticMethod(SearchActivity.class, "clearCandidateCache");
        previousClient = Global.client;
        firstTime = ReflectionHelpers.getStaticField(MainActivity.class, "firstTime");
        ReflectionHelpers.setStaticField(MainActivity.class, "firstTime", false);
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        settings = app.getSharedPreferences("Settings", 0);
        setting = app.getString(R.string.preference_key_use_account_tag);
        settings.edit().putBoolean(setting, true).commit();
        Global.initFromShared(app);
        AuthStore.saveApiKey(app, "advanced-search-fixture", true);
        database = new DatabaseHelper(app);
        Database.setDatabase(database.getWritableDatabase());
        database.getWritableDatabase().delete(Queries.TagTable.TABLE_NAME, null, null);
        replaceBlacklist(Arrays.asList(
            new Tag("manual selection", 100000, MANUAL_ID, TagType.TAG, TagStatus.DEFAULT),
            new Tag("automatic selection", 1, AUTOMATIC_ID, TagType.TAG, TagStatus.DEFAULT)));
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            HttpUrl url = chain.request().url();
            if (!url.encodedPath().endsWith("/search") && !url.encodedPath().endsWith("/galleries")
                && !url.encodedPath().endsWith("/galleries/tagged"))
                throw new IOException("Unexpected endpoint");
            paths.add(url.encodedPath());
            requestedTagIds.add(url.queryParameter("tag_id"));
            String query = url.queryParameter("query");
            queries.add(query == null ? "" : query);
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture")
                .body(ResponseBody.create("{\"num_pages\":1,\"result\":[{\"id\":71,\"media_id\":\"21\",\"tag_ids\":[58001]}]}", null))
                .build();
        }).build();
    }

    @After public void tearDown() {
        Global.client = previousClient;
        ReflectionHelpers.setStaticField(MainActivity.class, "firstTime", firstTime);
        AuthStore.clear(app);
        Login.updateUser(null);
        settings.edit().remove(setting).commit();
        if (database != null) database.close();
        ReflectionHelpers.setStaticField(Database.class, "database", null);
        Queries.setDb(null);
    }

    @Test public void staleRevisionBetweenSubmissionAndLaunchRequiresExplicitFallback() throws Exception {
        Intent intent = submit();
        replaceBlacklist(Collections.emptyList());
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            MainActivity activity = controller.get();
            awaitSearch(activity);
            assertTrue(queries.isEmpty());

            chooseFallback(activity);
            awaitSearch(activity);
            assertEquals(1, queries.size());
            assertManualOnly(queries.get(0));
        }
    }

    @Test public void tappingPlainHistoryOpensResultsAndBackReturnsToHistory() throws Exception {
        SearchHistoryStore.record(SearchHistoryEntry.legacy("older fixture", 1));
        SearchHistoryStore.record(SearchHistoryEntry.legacy("newer fixture", 2));
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            tapHistoryRow(activity, 1, 2);
            Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(intent);
            assertEquals(MainActivity.class.getName(), intent.getComponent().getClassName());
            assertFalse(activity.isFinishing());
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
            try (ActivityController<MainActivity> results = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                awaitSearch(results.get());
                assertEquals(Collections.singletonList("older fixture"), queries);
            }
            RecyclerView history = activity.findViewById(R.id.recycler);
            HistoryAdapter adapter = (HistoryAdapter) history.getAdapter();
            await(() -> {
                HistoryAdapter.ViewHolder row = adapter.onCreateViewHolder(history, 0);
                adapter.onBindViewHolder(row, 0);
                TextView title = row.itemView.findViewById(R.id.text);
                return "older fixture".contentEquals(title.getText());
            });
            assertEquals(2, adapter.getItemCount());
        }
    }

    @Test public void tappingAdvancedHistoryKeepsSavedFiltersAndAppliesCurrentAccountRules() throws Exception {
        int ignoredAccountTagId = 58003;
        replaceBlacklist(Arrays.asList(
            new Tag("manual selection", 1, MANUAL_ID, TagType.TAG, TagStatus.DEFAULT),
            new Tag("automatic selection", 1, AUTOMATIC_ID, TagType.TAG, TagStatus.DEFAULT),
            new Tag("ignored selection", 1, ignoredAccountTagId, TagType.TAG, TagStatus.DEFAULT)));
        Tag manual = new Tag("manual selection", 1, MANUAL_ID, TagType.TAG, TagStatus.ACCEPTED);
        Ranges ranges = new Ranges();
        ranges.setFromPage(10);
        ranges.setToPage(20);
        String sort = SortType.POPULAR_WEEKLY.getUrlAddition();
        SearchHistoryStore.record(new SearchHistoryEntry(0, "fixture", new ArrayList<>(Collections.singletonList(manual)),
            ranges, sort, true, true, new int[]{ignoredAccountTagId}, new int[]{MANUAL_ID}, 1));
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            tapHistoryRow(activity, 0, 1);
            ShadowActivity shadow = Shadows.shadowOf(activity);
            await(() -> shadow.peekNextStartedActivity() != null);
            Intent intent = shadow.getNextStartedActivity();
            assertEquals(MainActivity.class.getName(), intent.getComponent().getClassName());
            assertFalse(activity.isFinishing());
            String prefix = app.getPackageName();
            ArrayList<Tag> portable = intent.getParcelableArrayListExtra(prefix + ".TAGS");
            assertEquals(Collections.singletonList(manual), portable);
            assertEquals(TagStatus.ACCEPTED, portable.get(0).getStatus());
            assertArrayEquals(new int[]{ignoredAccountTagId}, intent.getIntArrayExtra(prefix + SearchActivity.MANUAL_TAG_IDS_EXTRA));
            assertArrayEquals(new int[]{MANUAL_ID}, intent.getIntArrayExtra(prefix + SearchActivity.LOCAL_RULE_IDS_EXTRA));
            try (ActivityController<MainActivity> results = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                assertEquals(SortType.POPULAR_WEEKLY, awaitSearch(results.get()).getSortType());
                assertEquals(1, queries.size());
                String query = queries.get(0);
                assertTrue(query.contains("fixture"));
                assertTrue(query.contains("tag:\"manual selection\""));
                assertFalse(query.contains("-tag:\"manual selection\""));
                assertTrue(query.contains("-tag:\"automatic selection\""));
                assertFalse(query.contains("ignored selection"));
                assertTrue(query.contains("pages:>=10"));
                assertTrue(query.contains("pages:<=20"));
            }
        }
    }

    @Test public void historyReplaysCurrentLocalExclusionsAndKeepsManualExclusions() throws Exception {
        Tag originalRule = new Tag("original local rule", 1, 58003, TagType.TAG, TagStatus.AVOIDED);
        Tag currentRule = new Tag("current local rule", 1, 58004, TagType.TAG, TagStatus.AVOIDED);
        Tag manual = new Tag("manual exclusion", 1, MANUAL_ID, TagType.TAG, TagStatus.AVOIDED);
        Queries.TagTable.updateTag(originalRule);
        String prefix = app.getPackageName();
        Intent editor = SearchActivity.editorIntent(app, "fixture", new ArrayList<>(Collections.singletonList(manual)),
            new Ranges(), SortType.RECENT_ALL_TIME, false);
        SearchActivity.putExactTagMatching(editor, prefix, false);
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class, editor).setup()) {
            SearchActivity activity = controller.get();
            await(() -> activity.findViewById(R.id.search_submit).isEnabled());
            ChipTag local = chip(activity.findViewById(R.id.tag_group), originalRule.getId());
            assertNotNull(local);
            assertEquals(TagStatus.AVOIDED, local.getTag().getStatus());
            SearchUiTestSupport.selectStatus(local, 1);
            assertEquals(TagStatus.ACCEPTED, local.getTag().getStatus());
            ViewGroup selected = activity.findViewById(R.id.search_selected_filters);
            Chip localOverride = (Chip) selected.getChildAt(1);
            assertTrue(localOverride.performCloseIconClick());
            assertEquals(TagStatus.AVOIDED, local.getTag().getStatus());

            activity.setQuery("fixture", true);
            Intent submitted = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(submitted);
            assertEquals(Collections.singletonList(manual), submitted.getParcelableArrayListExtra(prefix + ".TAGS"));
            try (ActivityController<MainActivity> results = Robolectric.buildActivity(MainActivity.class, submitted).setup()) {
                awaitSearch(results.get());
                assertTrue(queries.get(0).contains("-tag:\"original local rule\""));
                assertTrue(queries.get(0).contains("-tag:\"manual exclusion\""));
            }
        }

        originalRule.setStatus(TagStatus.DEFAULT);
        Queries.TagTable.updateTag(originalRule);
        Queries.TagTable.updateTag(currentRule);
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            tapHistoryRow(activity, 0, 1);
            try (Cursor rows = database.getReadableDatabase().query(SearchHistoryStore.TABLE_NAME,
                new String[]{"spec"}, null, null, null, null, null)) {
                assertTrue(rows.moveToFirst());
                String spec = rows.getString(0);
                assertTrue(spec.contains("manual exclusion"));
                assertFalse(spec.contains("local rule"));
            }
            Intent replayed = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(replayed);
            assertArrayEquals(new int[0], replayed.getIntArrayExtra(prefix + SearchActivity.LOCAL_RULE_IDS_EXTRA));
            try (ActivityController<MainActivity> results = Robolectric.buildActivity(MainActivity.class, replayed).setup()) {
                awaitSearch(results.get());
                assertEquals(2, queries.size());
                assertTrue(queries.get(1).contains("-tag:\"current local rule\""));
                assertTrue(queries.get(1).contains("-tag:\"manual exclusion\""));
                assertFalse(queries.get(1).contains("original local rule"));
            }
        }
    }

    @Test public void selectingCurrentAccountConditionDoesNotCreateAManualOverride() throws Exception {
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            awaitBlacklist(activity);
            ChipTag automatic = chip(activity.findViewById(R.id.tag_group), AUTOMATIC_ID);
            SearchUiTestSupport.selectStatus(automatic, 2);
            java.util.Set<Integer> decisions = ReflectionHelpers.getField(activity, "manualTagDecisions");
            assertFalse(decisions.contains(AUTOMATIC_ID));
            settings.edit().putBoolean(setting, false).commit();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            ChipTag remaining = chip(activity.findViewById(R.id.tag_group), AUTOMATIC_ID);
            assertTrue(remaining == null || remaining.getTag().getStatus() == TagStatus.DEFAULT);
        }
    }

    @Test public void browsedEditorMatchesParcelledTagWithoutDuplicatingOrChangingIt() throws Exception {
        Tag browsed = new Tag("manual choice", 1, MANUAL_ID, TagType.TAG, TagStatus.DEFAULT);
        Tag excluded = new Tag("manual choice", 1, MANUAL_ID, TagType.TAG, TagStatus.AVOIDED);
        Intent intent = new Intent(app, SearchActivity.class)
            .putExtra(app.getPackageName() + SearchActivity.BROWSED_TAG_EXTRA, browsed)
            .putParcelableArrayListExtra(app.getPackageName() + SearchActivity.INITIAL_TAGS_EXTRA,
                new java.util.ArrayList<>(java.util.Collections.singletonList(excluded)));
        android.os.Parcel parcel = android.os.Parcel.obtain();
        intent.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        Intent restored = Intent.CREATOR.createFromParcel(parcel);
        parcel.recycle();
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class, restored).setup()) {
            SearchActivity activity = controller.get();
            awaitBlacklist(activity);
            java.util.List<ChipTag> chips = ReflectionHelpers.getField(activity, "tags");
            assertEquals(1, chips.stream().filter(value -> value.getTag().getId() == MANUAL_ID).count());
            assertEquals(TagStatus.AVOIDED, chip(activity.findViewById(R.id.tag_group), MANUAL_ID).getTag().getStatus());
            java.util.Set<Integer> decisions = ReflectionHelpers.getField(activity, "manualTagDecisions");
            assertFalse(decisions.contains(MANUAL_ID));
        }
    }

    @Test public void accountSelectorCannotEditRetainedChipAfterAccountFiltersChange() throws Exception {
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            awaitBlacklist(activity);
            ChipTag merged = chip(activity.findViewById(R.id.tag_group), MANUAL_ID);
            View root = activity.getWindow().getDecorView();
            root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 1080, 1920);
            View anchor = activity.findViewById(R.id.toolbar);
            ReflectionHelpers.callInstanceMethod(activity, "showTagStatusDialog",
                ReflectionHelpers.ClassParameter.from(View.class, anchor),
                ReflectionHelpers.ClassParameter.from(ChipTag.class, merged),
                ReflectionHelpers.ClassParameter.from(boolean.class, true));
            View include = ContextMenuTestSupport.actions(anchor).get(1);
            settings.edit().putBoolean(setting, false).commit();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            include.performClick();
            assertEquals(TagStatus.DEFAULT, merged.getTag().getStatus());
            java.util.Set<Integer> decisions = ReflectionHelpers.getField(activity, "manualTagDecisions");
            assertFalse(decisions.contains(MANUAL_ID));
        }
    }

    @Test public void resultScreenRejectsMissingOrForeignAccountTags() throws Exception {
        Intent submitted = submit();
        for (boolean foreign : new boolean[]{false, true}) {
            Intent intent = new Intent(submitted);
            String key = app.getPackageName() + SearchActivity.ACCOUNT_TAGS_EXTRA;
            intent.removeExtra(key);
            if (foreign) {
                Bundle extras = new Bundle();
                extras.putBinder(key, new Binder());
                intent.putExtras(extras);
            }
            try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
                MainActivity activity = controller.get();
                awaitSearch(activity);
                assertTrue(queries.isEmpty());
                chooseFallback(activity);
                awaitSearch(activity);
                assertManualOnly(queries.get(0));
            }
            queries.clear();
        }
    }

    @Test public void acceptedFallbackSurvivesActivityRecreation() throws Exception {
        Intent intent = submit();
        replaceBlacklist(Collections.emptyList());
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            MainActivity activity = controller.get();
            chooseFallback(activity);
            awaitSearch(activity);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, queries.size());
            assertManualOnly(queries.get(0));

            controller.recreate();
            awaitSearch(controller.get());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(2, queries.size());
            assertManualOnly(queries.get(1));
            assertEquals(1, controller.get().adapter.getItemCount());
        }
    }

    @Test public void activityRecreationWithoutConfirmationStillRequiresFallback() throws Exception {
        Intent intent = submit();
        replaceBlacklist(Collections.emptyList());
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            awaitSearch(controller.get());
            assertTrue(queries.isEmpty());

            controller.recreate();
            MainActivity recreated = controller.get();
            awaitSearch(recreated);
            assertTrue(queries.isEmpty());

            chooseFallback(recreated);
            awaitSearch(recreated);
            assertEquals(1, queries.size());
            assertManualOnly(queries.get(0));
        }
    }

    @Test public void acceptedFallbackRestoresFromParceledStateWithoutTheHandoff() throws Exception {
        Intent intent = submit();
        replaceBlacklist(Collections.emptyList());
        Bundle state = new Bundle();
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            chooseFallback(controller.get());
            awaitSearch(controller.get());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, controller.get().adapter.getItemCount());
            controller.saveInstanceState(state);
        }

        intent.removeExtra(app.getPackageName() + SearchActivity.ACCOUNT_TAGS_EXTRA);
        try (ActivityController<MainActivity> controller =
                 Robolectric.buildActivity(MainActivity.class, intent).setup(parcelState(state))) {
            awaitSearch(controller.get());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(2, queries.size());
            assertManualOnly(queries.get(1));
            assertEquals(1, controller.get().adapter.getItemCount());
        }
    }

    @Test public void acceptedBrowseFallbackKeepsTheOriginalTagAfterRecreation() throws Exception {
        verifyBrowseFallbackAfterRecreation(true);
    }

    @Test public void browseRecreationWhileAwaitingConfirmationDoesNotBindANewCache() throws Exception {
        verifyBrowseFallbackAfterRecreation(false);
    }

    private void verifyBrowseFallbackAfterRecreation(boolean confirmBeforeRecreation) throws Exception {
        settings.edit().putBoolean(app.getString(R.string.key_ignore_tags), false).commit();
        Global.initFromShared(app);
        Tag browsed = new Tag("manual selection", 100000, MANUAL_ID, TagType.TAG, TagStatus.DEFAULT);
        Tag automatic = new Tag("automatic selection", 1, AUTOMATIC_ID, TagType.TAG, TagStatus.DEFAULT);
        replaceBlacklist(Collections.singletonList(automatic));
        Intent intent = new Intent(app, MainActivity.class)
            .putExtra(app.getPackageName() + ".ISBYTAG", true)
            .putExtra(app.getPackageName() + ".TAG", browsed);
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            awaitSearch(controller.get());
            assertTrue(queries.get(0).contains("-tag:\"automatic selection\""));

            replaceBlacklist(Collections.emptyList());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (confirmBeforeRecreation) {
                chooseFallback(controller.get());
                awaitSearch(controller.get());
            }
            replaceBlacklist(Collections.singletonList(automatic));

            controller.recreate();
            MainActivity recreated = controller.get();
            awaitSearch(recreated);
            if (!confirmBeforeRecreation) {
                assertEquals(1, queries.size());
                chooseFallback(recreated);
                awaitSearch(recreated);
            }
            int expectedQueries = confirmBeforeRecreation ? 3 : 2;
            assertEquals(expectedQueries, queries.size());
            assertEquals("/api/v2/galleries/tagged", paths.get(expectedQueries - 1));
            assertEquals(Integer.toString(MANUAL_ID), requestedTagIds.get(expectedQueries - 1));
            assertEquals("", queries.get(expectedQueries - 1));
            assertEquals("manual selection", recreated.getSupportActionBar().getTitle().toString());
        }
    }

    @Test public void advancedSearchDropsQueuedResultsAndSavesOnlyManualTags() throws Exception {
        Intent intent = submit();
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            MainActivity activity = controller.get();
            InspectorV3 request = awaitSearch(activity);
            assertEquals(1, queries.size());
            assertTrue(queries.get(0).contains("tag:\"manual selection\""));
            assertTrue(queries.get(0).contains("-tag:\"automatic selection\""));
            Queries.BookmarkTable.addBookmark(request);
            assertManualOnly(HttpUrl.get(Queries.BookmarkTable.getBookmarks().get(0).url).queryParameter("query"));

            AuthStore.saveApiKey(app, "another-advanced-search-fixture", true);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(0, activity.adapter.getItemCount());
            assertEquals(1, queries.size());

            chooseFallback(activity);
            awaitSearch(activity);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, activity.adapter.getItemCount());
            assertEquals(2, queries.size());
            assertManualOnly(queries.get(1));
        }
    }

    @Test public void plainFormSubmissionDoesNotAcquireBlacklistOnLaunch() throws Exception {
        settings.edit().putBoolean(setting, false).commit();
        Intent intent;
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            controller.get().setQuery("fixture", true);
            intent = Shadows.shadowOf(controller.get()).getNextStartedActivity();
            assertNotNull(intent);
        }
        settings.edit().putBoolean(setting, true).commit();
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            awaitSearch(controller.get());
            assertEquals(Collections.singletonList("fixture"), queries);
        }
    }

    @Test public void searchBarShowsSearchViewAndRestoresExpandedState() throws Exception {
        Bundle state = new Bundle();
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            awaitBlacklist(activity);
            com.theskyc.nreader.components.widgets.InlineSearchBar searchBar = activity.findViewById(R.id.toolbar);
            assertFalse(searchBar.isEditing());

            searchBar.performClick();

            assertTrue(searchBar.isEditing());
            controller.saveInstanceState(state);
            assertTrue(state.getBoolean("search.viewExpanded"));
            assertNotNull(state.getBooleanArray("search.expandedGroups"));
        }

        try (ActivityController<SearchActivity> controller =
                 Robolectric.buildActivity(SearchActivity.class).setup(parcelState(state))) {
            assertTrue(((com.theskyc.nreader.components.widgets.InlineSearchBar) controller.get().findViewById(R.id.toolbar)).isEditing());
        }
    }

    @Test public void materialSearchEditorSubmitsCurrentQuery() {
        settings.edit().putBoolean(setting, false).commit();
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            com.theskyc.nreader.components.widgets.InlineSearchBar searchView = activity.findViewById(R.id.toolbar);
            searchView.setQuery(" fixture ");

            searchView.getEditText().onEditorAction(EditorInfo.IME_ACTION_SEARCH);

            Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(intent);
            assertEquals("fixture", intent.getStringExtra(app.getPackageName() + ".QUERY"));
        }
    }

    @Test public void hardwareEnterSubmitsCurrentQueryOnce() {
        settings.edit().putBoolean(setting, false).commit();
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            com.theskyc.nreader.components.widgets.InlineSearchBar searchView = activity.findViewById(R.id.toolbar);
            searchView.show();
            searchView.setQuery(" fixture ");
            EditText editor = searchView.getEditText();

            editor.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
            editor.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));

            Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull("Hardware Enter should launch search results", intent);
            assertEquals("fixture", intent.getStringExtra(app.getPackageName() + ".QUERY"));
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        }
    }

    @Test public void emptySearchButtonLoadsAllGalleries() throws Exception {
        settings.edit().putBoolean(setting, false).commit();
        Global.updateSortType(app, SortType.RECENT_ALL_TIME);
        Intent intent;
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            await(() -> activity.findViewById(R.id.search_submit).isEnabled());
            assertTrue(activity.findViewById(R.id.search_submit).performClick());
            intent = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(intent);
        }
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            InspectorV3 inspector = awaitSearch(controller.get());
            assertEquals(ApiRequestType.BYSEARCH, inspector.getRequestType());
            assertEquals(Collections.singletonList("/api/v2/galleries"), paths);
            assertEquals(200, inspector.getResponseCode());
        }
    }

    @Test public void emptyPortableSearchDoesNotBecomeAHomeBookmark() throws Exception {
        Intent intent = submitEmptySearch();
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            InspectorV3 inspector = awaitSearch(controller.get());
            assertEquals(1, queries.size());
            assertTrue(queries.get(0).contains("-tag:\"automatic selection\""));
            Queries.BookmarkTable.addBookmark(inspector);
            InspectorV3 reopened = Queries.BookmarkTable.getBookmarks().get(0).createInspector(app, inspector.getResponse());
            assertEquals(ApiRequestType.BYSEARCH, reopened.getRequestType());
            assertTrue(HttpUrl.get(reopened.getUrl()).encodedPath().endsWith("/galleries"));
        }
    }

    @Test public void pendingEmptySearchRemainsAFormSearchAfterSavedStateRoundTrip() throws Exception {
        Intent intent = submitEmptySearch();
        Bundle state = new Bundle();
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            awaitSearch(controller.get());
            assertEquals(1, queries.size());
            replaceBlacklist(Collections.emptyList());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            controller.saveInstanceState(state);
        }

        intent.removeExtra(app.getPackageName() + SearchActivity.ACCOUNT_TAGS_EXTRA);
        try (ActivityController<MainActivity> controller =
                 Robolectric.buildActivity(MainActivity.class, intent).setup(parcelState(state))) {
            awaitSearch(controller.get());
            assertEquals(1, queries.size());
            chooseFallback(controller.get());
            InspectorV3 inspector = awaitSearch(controller.get());
            assertEquals(ApiRequestType.BYSEARCH, inspector.getRequestType());
            assertEquals(2, queries.size());
            assertEquals("", queries.get(1));
            assertTrue(paths.get(1).endsWith("/galleries"));
        }
    }

    private Intent submitEmptySearch() throws InterruptedException {
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            assertFalse(((com.theskyc.nreader.components.widgets.InlineSearchBar)
                activity.findViewById(R.id.toolbar)).isEditing());
            awaitBlacklist(activity);
            ViewGroup group = activity.findViewById(R.id.tag_group);
            SearchUiTestSupport.selectStatus(chip(group, MANUAL_ID), 0);
            ReflectionHelpers.callInstanceMethod(activity, "submitSearch",
                ReflectionHelpers.ClassParameter.from(String.class, ""),
                ReflectionHelpers.ClassParameter.from(boolean.class, false));
            Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(intent);
            return intent;
        }
    }

    private static Bundle parcelState(Bundle state) {
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(state);
            parcel.setDataPosition(0);
            return parcel.readBundle(MainActivity.class.getClassLoader());
        } finally {
            parcel.recycle();
        }
    }

    @Test public void savedPlanRetainsManualOverrideWithoutAutomaticSelection() throws Exception {
        Intent intent = submit();
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            MainActivity activity = controller.get();
            awaitSearch(activity);
            ReflectionHelpers.callInstanceMethod(activity, "saveSearchPlan");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(dialog);
            ViewGroup custom = dialog.findViewById(androidx.appcompat.R.id.custom);
            ((EditText) custom.findViewById(R.id.plan_name)).setText("Fixture plan");
            View confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            assertTrue(confirm.performClick());
            assertFalse(confirm.isEnabled());
            CountDownLatch committed = new CountDownLatch(1);
            SearchPlanStore.execute(committed::countDown);
            assertTrue(committed.await(5, TimeUnit.SECONDS));
            assertEquals(1, SearchPlanStore.list().size());
            assertManualOnly(SearchPlanStore.list().get(0).getAsString("query"));
        }
    }

    @Test public void clearFiltersRestoresAccountExclusionsWithoutChangingKeywords() throws Exception {
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            awaitBlacklist(activity);
            ViewGroup group = activity.findViewById(R.id.tag_group);
            SearchUiTestSupport.selectStatus(chip(group, MANUAL_ID), 1);
            SearchUiTestSupport.removeTag(chip(group, AUTOMATIC_ID));
            activity.setQuery("fixture", false);
            com.theskyc.nreader.api.components.Ranges ranges = ReflectionHelpers.getField(activity, "ranges");
            ranges.setFromPage(20);
            activity.findViewById(R.id.search_clear_filters).performClick();
            AlertDialog dialog = (AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            awaitBlacklist(activity);
            assertEquals("fixture", ((com.theskyc.nreader.components.widgets.InlineSearchBar)
                activity.findViewById(R.id.toolbar)).getQuery().toString());
            assertTrue(((com.theskyc.nreader.api.components.Ranges)
                ReflectionHelpers.getField(activity, "ranges")).isDefault());
            assertEquals(TagStatus.AVOIDED, chip(group, MANUAL_ID).getTag().getStatus());
            assertEquals(TagStatus.AVOIDED, chip(group, AUTOMATIC_ID).getTag().getStatus());
        }
    }

    @Test public void blacklistRefreshDoesNotReapplyClearedOrRemovedSelections() throws Exception {
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            ViewGroup group = activity.findViewById(R.id.tag_group);
            awaitBlacklist(activity);
            ChipTag neutral = chip(group, MANUAL_ID);
            ChipTag removed = chip(group, AUTOMATIC_ID);
            assertNotNull(neutral);
            assertNotNull(removed);
            SearchUiTestSupport.selectStatus(neutral, 0);
            assertEquals(TagStatus.DEFAULT, neutral.getTag().getStatus());
            SearchUiTestSupport.removeTag(removed);
            controller.recreate();
            activity = controller.get();
            group = activity.findViewById(R.id.tag_group);
            awaitBlacklist(activity);
            neutral = chip(group, MANUAL_ID);
            assertNotNull(neutral);
            assertEquals(TagStatus.DEFAULT, neutral.getTag().getStatus());
            assertEquals(TagStatus.DEFAULT, chip(group, AUTOMATIC_ID).getTag().getStatus());
            replaceBlacklist(Arrays.asList(
                new Tag("manual selection", 100000, MANUAL_ID, TagType.TAG, TagStatus.DEFAULT),
                new Tag("automatic selection", 1, AUTOMATIC_ID, TagType.TAG, TagStatus.DEFAULT)));
            awaitBlacklist(activity);
            assertEquals(TagStatus.DEFAULT, neutral.getTag().getStatus());
            assertEquals(TagStatus.DEFAULT, chip(group, AUTOMATIC_ID).getTag().getStatus());
        }
    }

    @Test public void lazyCandidatesPreserveAccountExclusionsUntilTheirRevisionChanges() throws Exception {
        int artistId = 58003;
        Tag artist = new Tag("artist fixture", 1_000_000_000, artistId, TagType.ARTIST, TagStatus.DEFAULT);
        Queries.TagTable.insert(artist);
        replaceBlacklist(Collections.singletonList(artist));
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            ViewGroup artists = activity.findViewById(R.id.artist_group);
            awaitBlacklist(activity);
            ChipTag chip = chip(artists, artistId);
            assertNotNull(chip);
            assertEquals(TagStatus.AVOIDED, chip.getTag().getStatus());

            activity.findViewById(R.id.artist_header).performClick();
            ExecutorService loader = ReflectionHelpers.getField(activity, "tagLoader");
            loader.submit(() -> {}).get(5, TimeUnit.SECONDS);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(TagStatus.AVOIDED, chip.getTag().getStatus());
            assertEquals(View.GONE, chip.getVisibility());

            replaceBlacklist(Collections.emptyList());
            awaitBlacklist(activity);
            await(() -> chip(artists, artistId) == chip && chip.getVisibility() == View.VISIBLE
                && chip.getTag().getStatus() == TagStatus.DEFAULT);
            assertEquals(chip, chip(artists, artistId));
            assertEquals(TagStatus.DEFAULT, chip.getTag().getStatus());
            assertEquals(View.VISIBLE, chip.getVisibility());
        }
    }

    private static void awaitBlacklist(SearchActivity activity) throws InterruptedException {
        long expected = Login.currentOnlineTagsRevision();
        for (int attempt = 0; attempt < 100; attempt++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            long applied = ReflectionHelpers.getField(activity, "onlineChipsRevision");
            if (applied == expected) return;
            Thread.sleep(20);
        }
        throw new AssertionError("Search form did not apply the blacklist revision");
    }

    private static void tapHistoryRow(SearchActivity activity, int position, int expectedCount) throws InterruptedException {
        RecyclerView history = activity.findViewById(R.id.recycler);
        HistoryAdapter adapter = (HistoryAdapter) history.getAdapter();
        await(() -> adapter.getItemCount() == expectedCount);
        HistoryAdapter.ViewHolder row = adapter.onCreateViewHolder(history, 0);
        adapter.onBindViewHolder(row, position);
        assertTrue(row.itemView.findViewById(R.id.master_layout).performClick());
    }

    private static void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (condition.getAsBoolean()) return;
            Thread.sleep(20);
        } while (System.nanoTime() < deadline);
        assertTrue(condition.getAsBoolean());
    }

    private Intent submit() throws Exception {
        try (ActivityController<SearchActivity> controller = Robolectric.buildActivity(SearchActivity.class).setup()) {
            SearchActivity activity = controller.get();
            ViewGroup group = activity.findViewById(R.id.tag_group);
            ChipTag manual = null;
            ChipTag automatic = null;
            for (int attempt = 0; attempt < 100 && (manual == null || automatic == null); attempt++) {
                Thread.sleep(20);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                manual = chip(group, MANUAL_ID);
                automatic = chip(group, AUTOMATIC_ID);
            }
            assertNotNull(manual);
            assertNotNull(automatic);
            assertEquals(TagStatus.AVOIDED, automatic.getTag().getStatus());
            assertEquals(TagStatus.AVOIDED, manual.getTag().getStatus());
            SearchUiTestSupport.selectStatus(manual, 1);
            assertEquals(TagStatus.ACCEPTED, manual.getTag().getStatus());
            activity.setQuery("fixture", true);
            Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(intent);
            ArrayList<Tag> portable = intent.getParcelableArrayListExtra(app.getPackageName() + ".TAGS");
            assertNotNull(portable);
            assertEquals(1, portable.size());
            assertEquals(MANUAL_ID, portable.get(0).getId());
            Parcel parcel = Parcel.obtain();
            try {
                intent.writeToParcel(parcel, 0);
                parcel.setDataPosition(0);
                return Intent.CREATOR.createFromParcel(parcel);
            } finally {
                parcel.recycle();
            }
        }
    }

    private void replaceBlacklist(List<Tag> tags) {
        String identity = AuthStore.activeIdentity(app);
        assertTrue(Login.replaceOnlineTags(app, identity, Login.beginOnlineTagsLoad(app, identity), tags));
    }

    private static ChipTag chip(ViewGroup group, int id) {
        for (int index = 0; index < group.getChildCount(); index++) {
            View child = group.getChildAt(index);
            if (child instanceof ChipTag && ((ChipTag) child).getTag().getId() == id) return (ChipTag) child;
        }
        return null;
    }

    private static InspectorV3 awaitSearch(MainActivity activity) throws InterruptedException {
        InspectorV3 inspector = ReflectionHelpers.getField(activity, "inspector");
        inspector.join(5000);
        assertFalse(inspector.isAlive());
        return inspector;
    }

    private static void chooseFallback(MainActivity activity) {
        android.view.View content = activity.findViewById(R.id.account_notice_slot);
        assertEquals(View.VISIBLE, content.getVisibility());
        android.widget.Button action = FeedbackTestSupport.findButton(content,
            activity.getString(R.string.online_blacklist_search_without));
        assertNotNull(action);
        assertTrue(action.performClick());
    }

    private static void assertManualOnly(String query) {
        assertTrue(query.contains("fixture"));
        assertTrue(query.contains("tag:\"manual selection\""));
        assertFalse(query.contains("automatic selection"));
    }
}
