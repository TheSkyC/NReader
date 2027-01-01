package com.theskyc.nreader.settings.search;

import android.app.Application;

import com.theskyc.nreader.settings.search.SettingsSearchHistory.Section;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SettingsSearchHistoryTest {
    @Test
    public void keepsFiveDistinctIdsAndPrunesUnavailableEntries() {
        Application application = RuntimeEnvironment.getApplication();
        SettingsSearchHistory history = new SettingsSearchHistory(application);
        for (int index = 0; index < 6; index++) history.recordSearch(null, "MAIN/" + index);
        history.recordSearch(null, "MAIN/3");
        assertEquals(List.of("MAIN/3", "MAIN/5", "MAIN/4", "MAIN/2", "MAIN/1"), history.recent());

        for (int index = 1; index <= 5; index++) assertTrue(history.pin("MAIN/" + index));
        assertFalse(history.pin("MAIN/6"));
        history.prune(id -> !id.equals("MAIN/2"));
        history.removeRecent("MAIN/4");
        assertEquals(List.of("MAIN/3", "MAIN/5", "MAIN/1"), history.recent());
        history.unpin("MAIN/1");
        assertTrue(history.pin("MAIN/6"));
        history.clearHistory(Section.RECENT);
        SettingsSearchHistory reopened = new SettingsSearchHistory(application);
        assertTrue(reopened.recent().isEmpty());
        assertEquals(List.of("MAIN/3", "MAIN/4", "MAIN/5", "MAIN/6"), reopened.pinned());
    }

    @Test
    public void boundsQueriesAndKeepsTheLastUsedSpelling() {
        SettingsSearchHistory history = new SettingsSearchHistory(RuntimeEnvironment.getApplication());
        for (int index = 0; index < 8; index++) history.recordSearch("query " + index, null);
        history.recordSearch(" ＡＰＩ ", "MAIN/api");
        history.recordSearch("api", null);
        history.recordSearch("　", null);
        history.recordSearch("a".repeat(SettingsSearchIndex.MAX_QUERY_LENGTH + 1), null);
        assertEquals(List.of("api", "query 7", "query 6", "query 5", "query 4", "query 3", "query 2", "query 1"),
            history.queries());
        assertEquals(List.of("MAIN/api"), history.recent());
        history.removeQuery("ＡＰＩ");
        assertEquals(7, history.queries().size());
        assertEquals("query 7", history.queries().get(0));
    }

    @Test
    public void clearsAndRestoresEachSectionWithoutChangingTheOtherSectionOrPins() {
        Application application = RuntimeEnvironment.getApplication();
        SettingsSearchHistory history = new SettingsSearchHistory(application);
        history.recordSearch("reader", "MAIN/reader");
        history.recordSearch("API", "MAIN/api");
        history.pin("MAIN/api");
        SettingsSearchHistory.ClearedHistory queries = history.clearHistory(Section.QUERIES);

        SettingsSearchHistory reopened = new SettingsSearchHistory(application);
        assertTrue(reopened.queries().isEmpty());
        assertEquals(List.of("MAIN/api", "MAIN/reader"), reopened.recent());
        assertEquals(List.of("MAIN/api"), reopened.pinned());
        reopened.recordSearch("api", null);
        reopened.recordSearch("cache", "MAIN/cache");
        history.restoreHistory(queries);

        assertEquals(List.of("cache", "api", "reader"), reopened.queries());
        assertEquals(List.of("MAIN/cache", "MAIN/api", "MAIN/reader"), reopened.recent());
        assertEquals(List.of("MAIN/api"), reopened.pinned());

        SettingsSearchHistory.ClearedHistory recent = history.clearHistory(Section.RECENT);
        assertTrue(reopened.recent().isEmpty());
        assertEquals(List.of("cache", "api", "reader"), reopened.queries());
        reopened.recordSearch(null, "MAIN/reader");
        reopened.recordSearch(null, "MAIN/new");
        history.restoreHistory(recent);

        assertEquals(List.of("MAIN/new", "MAIN/reader", "MAIN/cache", "MAIN/api"), reopened.recent());
        assertEquals(List.of("cache", "api", "reader"), reopened.queries());
        assertEquals(List.of("MAIN/api"), reopened.pinned());
    }
}
