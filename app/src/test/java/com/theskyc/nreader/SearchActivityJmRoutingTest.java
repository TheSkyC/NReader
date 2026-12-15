package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;

import org.junit.Test;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@Config(manifest = Config.NONE)
@RunWith(RobolectricTestRunner.class)
public class SearchActivityJmRoutingTest {
    @Test public void jmSearchReturnsToSharedMainActivity() {
        Application app = RuntimeEnvironment.getApplication();
        Intent intent = SearchActivity.createJmSearchIntent(app, "keyword");

        assertEquals(MainActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals("keyword", intent.getStringExtra(MainActivity.JM_SEARCH_QUERY_EXTRA));
        assertTrue((intent.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0);
        assertTrue((intent.getFlags() & Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0);
    }
}
