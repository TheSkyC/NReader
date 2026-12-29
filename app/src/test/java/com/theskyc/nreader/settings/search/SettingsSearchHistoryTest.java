package com.theskyc.nreader.settings.search;

import android.app.Application;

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
        for (int index = 0; index < 6; index++) history.record("MAIN/" + index);
        history.record("MAIN/3");
        assertEquals(List.of("MAIN/3", "MAIN/5", "MAIN/4", "MAIN/2", "MAIN/1"), history.recent());

        for (int index = 1; index <= 5; index++) assertTrue(history.pin("MAIN/" + index));
        assertFalse(history.pin("MAIN/6"));
        history.prune(id -> !id.equals("MAIN/2"));
        history.removeRecent("MAIN/4");
        assertEquals(List.of("MAIN/3", "MAIN/5", "MAIN/1"), history.recent());
        history.unpin("MAIN/1");
        assertTrue(history.pin("MAIN/6"));
        history.clearRecent();
        SettingsSearchHistory reopened = new SettingsSearchHistory(application);
        assertTrue(reopened.recent().isEmpty());
        assertEquals(List.of("MAIN/3", "MAIN/4", "MAIN/5", "MAIN/6"), reopened.pinned());
    }
}
