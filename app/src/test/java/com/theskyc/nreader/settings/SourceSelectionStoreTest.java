package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import com.theskyc.nreader.api.source.SourceId;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 28, application = android.app.Application.class)
public class SourceSelectionStoreTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("source_selection", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test
    public void defaultsToNhentaiAndRestoresSelectedSource() {
        assertEquals(SourceId.NHENTAI, SourceSelectionStore.selected(context));

        SourceSelectionStore.select(context, SourceId.JMCOMIC);

        assertEquals(SourceId.JMCOMIC, SourceSelectionStore.selected(context));
    }

    @Test
    public void invalidPersistedSourceFallsBackToNhentai() {
        context.getSharedPreferences("source_selection", Context.MODE_PRIVATE)
            .edit().putString("selected_source", "invalid source").commit();

        assertEquals(SourceId.NHENTAI, SourceSelectionStore.selected(context));
    }

    @Test
    public void rejectsSourcesWithoutAnExploreRoute() {
        assertThrows(IllegalArgumentException.class,
            () -> SourceSelectionStore.select(context, SourceId.of("future_source")));
    }
}
