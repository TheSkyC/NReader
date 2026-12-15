package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;

import com.theskyc.nreader.api.source.SourceId;

import org.junit.Test;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@Config(manifest = Config.NONE)
@RunWith(RobolectricTestRunner.class)
public class SearchActivityJmRoutingTest {
    @Test public void sourceSearchReturnsToSharedExploreHost() {
        Application app = RuntimeEnvironment.getApplication();
        Intent intent = SearchActivity.createSourceSearchIntent(app, SourceId.JMCOMIC, "keyword");

        assertEquals(MainActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals(SourceId.JMCOMIC.value(), intent.getStringExtra(MainActivity.SOURCE_SEARCH_ID_EXTRA));
        assertEquals("keyword", intent.getStringExtra(MainActivity.SOURCE_SEARCH_QUERY_EXTRA));
        assertTrue((intent.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0);
        assertTrue((intent.getFlags() & Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0);
    }
}
