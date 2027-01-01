// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.classes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.net.Uri;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.components.Ranges;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.ApiRequestType;
import com.theskyc.nreader.api.enums.Language;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.api.enums.SpecialTagIds;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class BookmarkTest {
    private DatabaseHelper helper;

    @Before
    public void setUp() {
        RuntimeEnvironment.getApplication().deleteDatabase("Entries.db");
        helper = new DatabaseHelper(RuntimeEnvironment.getApplication());
        helper.getWritableDatabase();
    }

    @After
    public void tearDown() {
        helper.close();
    }

    @Test
    public void navigationLabelsUseTheInterfaceLocaleWithoutChangingSavedUrls() {
        Bookmark home = new Bookmark("https://nhentai.net/api/v2/galleries/all?page=3", 3, ApiRequestType.BYALL, 0);
        Bookmark favorites = new Bookmark("https://nhentai.net/api/v2/favorites?page=2", 2, ApiRequestType.FAVORITE, 0);
        String[] locales = {"ar-SA", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP",
            "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"};
        for (String languageTag : locales) {
            Context context = localizedContext(languageTag);
            assertEquals(context.getString(R.string.bookmark_home), home.getDisplayName(context));
            assertEquals(context.getString(R.string.online_favorite_manga), favorites.getDisplayName(context));
        }
        assertEquals("https://nhentai.net/api/v2/galleries/all?page=3", home.url);
        assertEquals("https://nhentai.net/api/v2/favorites?page=2", favorites.url);
    }

    @Test
    public void tagLabelIsLocalizedButItsCanonicalNameAndQueryArePreserved() {
        helper.getWritableDatabase().execSQL(
            "INSERT INTO Tags (idTag, name, type, count) VALUES (100000000, 'example artist', 4, 100)");
        Bookmark bookmark = new Bookmark("https://nhentai.net/api/v2/search?query=artist%3Aexample&page=2",
            2, ApiRequestType.BYTAG, 100000000);
        Context context = localizedContext("zh-TW");
        assertEquals(context.getString(R.string.search_selected_filter,
            context.getString(R.string.artists), "example artist"), bookmark.getDisplayName(context));
        assertEquals("example artist", bookmark.createInspector(context, null).getTag().getName());
        Bookmark search = new Bookmark("https://nhentai.net/api/v2/search?query=pages%3A%3E%3D20", 1, ApiRequestType.BYSEARCH, 0);
        assertEquals("pages:>=20", search.getDisplayName(context));
    }

    @Test
    public void emptySearchBookmarksKeepALocalizedLabelAndRemainUsable() {
        Context context = localizedContext("it-IT");
        for (String suffix : new String[]{"", "?query=", "?q=", "?query=%20"}) {
            String url = "https://nhentai.net/api/v2/search" + suffix;
            Bookmark bookmark = new Bookmark(url, 3, ApiRequestType.BYSEARCH, 0);
            assertEquals(context.getString(R.string.search), bookmark.getDisplayName(context));
            InspectorV3 inspector = bookmark.createInspector(context, null);
            assertEquals(ApiRequestType.BYSEARCH, inspector.getRequestType());
            assertEquals("3", Uri.parse(inspector.getUrl()).getQueryParameter("page"));
            assertEquals(url, bookmark.url);
        }
    }

    @Test
    public void popularBookmarksKeepTheSortAndDoNotSaveTheRequestOnlyFilter() {
        Context context = localizedContext("it-IT");
        InspectorV3 home = InspectorV3.savedHomeInspector(context, 3, SortType.POPULAR_MONTH, null);
        InspectorV3 search = InspectorV3.submittedSearchInspector(context, "", Collections.emptyList(),
            SortType.POPULAR_MONTH, new Ranges(), null, false, null);
        search.setPage(3);
        for (InspectorV3 original : List.of(home, search)) {
            String savedUrl = Bookmark.captureUrl(original);
            assertEquals("", Uri.parse(savedUrl).getQueryParameter("query"));
            Bookmark bookmark = new Bookmark(savedUrl, original.getPage(), original.getRequestType(), 0);
            int label = original == home ? R.string.bookmark_home : R.string.search;
            assertEquals(context.getString(label), bookmark.getDisplayName(context));
            InspectorV3 replay = bookmark.createInspector(context, null);
            assertEquals(original.getRequestType(), replay.getRequestType());
            assertEquals("", replay.getSearchQuery());
            assertEquals(3, replay.getPage());
            assertEquals(SortType.POPULAR_MONTH, replay.getSortType());
            assertEquals(original.getUrl(), replay.getUrl());
        }
    }

    @Test
    public void existingPopularBookmarkWithTheOldTermRemainsReadable() {
        Context context = localizedContext("it-IT");
        String savedUrl = "https://nhentai.net/api/v2/search?query=-nclientv3&page=3&sort=popular-week";
        Bookmark bookmark = new Bookmark(savedUrl, 3, ApiRequestType.BYSEARCH, 0);
        assertEquals("-nclientv3", bookmark.createInspector(context, null).getSearchQuery());
        assertEquals(savedUrl, bookmark.url);
    }

    @Test
    public void missingBookmarkMetadataUsesALocalizedExplanation() {
        Bookmark bookmark = new Bookmark("https://nhentai.net/api/v2/search", 1, ApiRequestType.BYTAG, 100000001);
        Context context = localizedContext("ja-JP");
        assertEquals(context.getString(R.string.search_bookmark_unavailable), bookmark.getDisplayName(context));
        assertNull(bookmark.createInspector(context, null));
    }

    private Context localizedContext(String languageTag) {
        Application app = RuntimeEnvironment.getApplication();
        Configuration configuration = new Configuration(app.getResources().getConfiguration());
        configuration.setLocale(Locale.forLanguageTag(languageTag));
        return app.createConfigurationContext(configuration);
    }

    @Test
    public void searchBookmarkRestoresCompleteQuerySortAndPage() {
        String query = "artist:example -tag:excluded pages:>=20 uploaded:<=2w";
        String savedUrl = new Uri.Builder().scheme("https").authority("nhentai.net")
            .path("/api/v2/search").appendQueryParameter("query", query)
            .appendQueryParameter("page", "3").appendQueryParameter("sort", "popular-week").build().toString();
        Bookmark bookmark = new Bookmark(savedUrl, 3, ApiRequestType.BYSEARCH, 0);
        InspectorV3 inspector = bookmark.createInspector(RuntimeEnvironment.getApplication(), null);
        assertEquals(SortType.POPULAR_WEEKLY, inspector.getSortType());
        Uri restored = Uri.parse(inspector.getUrl());
        assertEquals(query, restored.getQueryParameter("query"));
        assertEquals("popular-week", restored.getQueryParameter("sort"));
        assertEquals("3", restored.getQueryParameter("page"));

        inspector.setPage(4);
        restored = Uri.parse(inspector.getUrl());
        assertEquals(query, restored.getQueryParameter("query"));
        assertEquals("popular-week", restored.getQueryParameter("sort"));
        assertEquals("4", restored.getQueryParameter("page"));
    }

    @Test
    public void sortNamesMatchWholeValue() {
        assertEquals(SortType.POPULAR_ALL_TIME, SortType.findFromAddition("popular"));
        assertEquals(SortType.POPULAR_WEEKLY, SortType.findFromAddition("popular-week"));
        assertEquals(SortType.POPULAR_DAILY, SortType.findFromAddition("popular-today"));
        assertEquals(SortType.POPULAR_MONTH, SortType.findFromAddition("popular-month"));
        assertEquals(SortType.RECENT_ALL_TIME, SortType.findFromAddition("unpopular"));
    }

    @Test
    public void customTagBookmarkReplaysQueryRatherThanResolvingAnId() {
        Tag term = new Tag("unknown term", 0, SpecialTagIds.INVALID_ID, TagType.TAG, TagStatus.ACCEPTED);
        InspectorV3 original = InspectorV3.searchInspector(RuntimeEnvironment.getApplication(), "",
            Collections.singleton(term), 3, SortType.POPULAR_WEEKLY, null, null);
        Queries.BookmarkTable.addBookmark(original);
        Bookmark bookmark = Queries.BookmarkTable.getBookmarks().get(0);

        InspectorV3 replay = bookmark.createInspector(RuntimeEnvironment.getApplication(), null);
        Uri restored = Uri.parse(replay.getUrl());
        assertEquals(term.toQueryTag(), restored.getQueryParameter("query").trim());
        assertEquals(ApiRequestType.BYSEARCH, replay.getRequestType());
        assertEquals(0, bookmark.tag);
        assertEquals("3", restored.getQueryParameter("page"));
        assertEquals("popular-week", restored.getQueryParameter("sort"));
    }

    @Test
    public void customTagsWithDifferentTermsBothReachTheQuery() {
        Tag first = new Tag("first", 0, SpecialTagIds.INVALID_ID, TagType.TAG, TagStatus.ACCEPTED);
        Tag second = new Tag("second", 0, SpecialTagIds.INVALID_ID, TagType.TAG, TagStatus.AVOIDED);
        InspectorV3 inspector = InspectorV3.searchInspector(RuntimeEnvironment.getApplication(), "",
            List.of(first, second), 1, SortType.RECENT_ALL_TIME, null, null);
        String query = Uri.parse(inspector.getUrl()).getQueryParameter("query");
        assertTrue(query.contains(first.toQueryTag()));
        assertTrue(query.contains(second.toQueryTag()));
    }

    @Test
    public void siteTagBookmarkFollowsCanonicalRename() {
        Application app = RuntimeEnvironment.getApplication();
        Global.updateOnlyLanguage(app, Language.ALL);
        helper.getWritableDatabase().execSQL(
            "INSERT INTO Tags (idTag, name, type, count) VALUES (100000000, 'old name', 3, 100)");
        Tag siteTag = Queries.TagTable.getTagById(100000000);
        InspectorV3 original = InspectorV3.searchInspector(app, "",
            Collections.singleton(siteTag), 2, SortType.RECENT_ALL_TIME, null, null);
        Queries.BookmarkTable.addBookmark(original);
        helper.getWritableDatabase().execSQL("UPDATE Tags SET name = 'new name' WHERE idTag = 100000000");
        helper.getWritableDatabase().execSQL(
            "INSERT INTO TagRules (idTag, name, type, status) VALUES (100000000, 'new name', 3, 1)");
        Global.updateOnlyLanguage(app, Language.ENGLISH);
        try {
            Bookmark bookmark = Queries.BookmarkTable.getBookmarks().get(0);
            InspectorV3 replay = bookmark.createInspector(app, null);
            assertEquals(ApiRequestType.BYTAG, replay.getRequestType());
            assertEquals(100000000, replay.getTag().getId());
            assertEquals("new name", replay.getTag().getName());
            assertEquals("100000000", Uri.parse(replay.getUrl()).getQueryParameter("tag_id"));
            assertEquals(TagStatus.AVOIDED, Queries.TagTable.getTagById(100000000).getStatus());
        } finally {
            Global.updateOnlyLanguage(app, Language.ALL);
        }
    }

    @Test
    public void exactBookmarksKeepSameNamedIdsAndRestoreCombinedConditions() {
        Application app = RuntimeEnvironment.getApplication();
        Tag first = new Tag("same name", 10, 100000000, TagType.ARTIST, TagStatus.ACCEPTED);
        Tag second = new Tag("same name", 10, 100000001, TagType.ARTIST, TagStatus.ACCEPTED);
        Tag language = new Tag("english", 0, SpecialTagIds.LANGUAGE_ENGLISH, TagType.LANGUAGE, TagStatus.ACCEPTED);
        Tag excluded = new Tag("excluded", 0, 100000002, TagType.TAG, TagStatus.AVOIDED);
        Ranges ranges = new Ranges();
        ranges.setFromPage(20);
        for (Tag selected : List.of(first, second)) {
            InspectorV3 browse = InspectorV3.savedTagSearchInspector(app, selected, "fixture keyword",
                List.of(selected, language, excluded), 3, SortType.POPULAR_WEEKLY, ranges, null);
            Queries.BookmarkTable.addBookmark(browse);
        }
        Queries.TagTable.insert(new Tag("renamed", 10, first.getId(), TagType.ARTIST, TagStatus.DEFAULT));

        List<Bookmark> bookmarks = Queries.BookmarkTable.getBookmarks();
        assertEquals(2, bookmarks.size());
        for (Bookmark bookmark : bookmarks) {
            InspectorV3 inspector = bookmark.createInspector(app, null);
            assertEquals(bookmark.tag, inspector.getBrowsedTag().getId());
            String name = bookmark.tag == first.getId() ? "renamed" : second.getName();
            assertEquals(name, inspector.getBrowsedTag().getName());
            assertEquals("fixture keyword", inspector.getSearchQuery());
            assertEquals(20, inspector.getSearchRanges().getFromPage());
            Uri url = Uri.parse(inspector.getUrl());
            assertEquals("/api/v2/search", url.getPath());
            assertEquals("3", url.getQueryParameter("page"));
            assertEquals("popular-week", url.getQueryParameter("sort"));
            String query = url.getQueryParameter("query");
            assertTrue(query.contains("artist:\"" + name + "\""));
            assertTrue(query.contains(language.toQueryTag()));
            assertTrue(query.contains(excluded.toQueryTag()));
        }
    }

    @Test
    public void advancedBookmarksKeepBothMatchingModesAndEveryTagId() {
        Application app = RuntimeEnvironment.getApplication();
        List<Tag> tags = List.of(new Tag("same", 1, 100000001, TagType.ARTIST, TagStatus.ACCEPTED),
            new Tag("same", 1, 100000002, TagType.ARTIST, TagStatus.AVOIDED));
        for (boolean exact : new boolean[]{false, true}) {
            InspectorV3 search = InspectorV3.submittedSearchInspector(app, "fixture", tags,
                SortType.POPULAR_WEEKLY, new Ranges(), null, false, null, 0, exact, new int[0]);
            search.setPage(3);
            Queries.BookmarkTable.addBookmark(search);
        }
        List<Bookmark> bookmarks = Queries.BookmarkTable.getBookmarks();
        assertEquals(2, bookmarks.size());
        for (Bookmark bookmark : bookmarks) {
            InspectorV3 replay = bookmark.createInspector(app, null);
            assertNotNull(replay.getExactTagMatching());
            assertEquals("fixture", replay.getSearchQuery());
            assertEquals(3, replay.getPage());
            assertEquals(2, replay.copyPortableTags().size());
            String query = Uri.parse(replay.getUrl()).getQueryParameter("query");
            assertEquals(!replay.getExactTagMatching(), query.contains("-artist:"));
        }
    }

    @Test
    public void missingTagBookmarkCanReplayItsSavedQuery() {
        Bookmark bookmark = new Bookmark("https://nhentai.net/api/v2/search?query=tag%3A%22saved%22&page=3",
            3, ApiRequestType.BYTAG, 100000001);
        InspectorV3 replay = bookmark.createInspector(RuntimeEnvironment.getApplication(), null);
        assertEquals(ApiRequestType.BYSEARCH, replay.getRequestType());
        assertEquals("tag:\"saved\"", Uri.parse(replay.getUrl()).getQueryParameter("query"));
    }

    @Test
    public void missingTagAndEmptyQueryDoNotOpenUnfilteredResults() {
        Bookmark bookmark = new Bookmark("https://nhentai.net/api/v2/search?query=&page=3",
            3, ApiRequestType.BYTAG, 100000001);
        assertNull(bookmark.createInspector(RuntimeEnvironment.getApplication(), null));
    }

    @Test
    public void tagBookmarkReadsSortFromQueryParameter() {
        Bookmark bookmark = new Bookmark("https://nhentai.net/api/v2/search?query=language%3Aenglish&page=2&sort=popular-month",
            2, ApiRequestType.BYTAG, SpecialTagIds.LANGUAGE_ENGLISH);
        InspectorV3 inspector = bookmark.createInspector(RuntimeEnvironment.getApplication(), null);
        assertEquals("popular-month", Uri.parse(inspector.getUrl()).getQueryParameter("sort"));
        assertEquals("2", Uri.parse(inspector.getUrl()).getQueryParameter("page"));
    }
}
