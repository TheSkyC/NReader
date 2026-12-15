package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceDescriptor;
import com.theskyc.nreader.api.source.SourceRegistry;
import com.theskyc.nreader.components.BundledSources;

import java.util.Arrays;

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
        assertEquals(SourceId.NHENTAI, SourceSelectionStore.selected(context, registry(), SourceId.NHENTAI));

        SourceSelectionStore.select(context, SourceId.JMCOMIC, registry());

        assertEquals(SourceId.JMCOMIC, SourceSelectionStore.selected(context, registry(), SourceId.NHENTAI));
    }

    @Test
    public void invalidPersistedSourceFallsBackToNhentai() {
        context.getSharedPreferences("source_selection", Context.MODE_PRIVATE)
            .edit().putString("selected_source", "invalid source").commit();

        assertEquals(SourceId.NHENTAI, SourceSelectionStore.selected(context, registry(), SourceId.NHENTAI));
    }

    @Test
    public void acceptsAnyRegisteredAvailableSource() {
        SourceRegistry sources = new SourceRegistry(Arrays.asList(
            new SourceDescriptor(SourceId.NHENTAI, 1, true),
            new SourceDescriptor(SourceId.JMCOMIC, 2, true),
            new SourceDescriptor(SourceId.of("future_source"), 3, true)));

        SourceSelectionStore.select(context, SourceId.of("future_source"), sources);

        assertEquals(SourceId.of("future_source"),
            SourceSelectionStore.selected(context, sources, SourceId.NHENTAI));
    }

    @Test
    public void unavailablePersistedSourceFallsBackToAvailableSource() {
        SourceId futureSource = SourceId.of("future_source");
        SourceRegistry sources = new SourceRegistry(Arrays.asList(
            new SourceDescriptor(SourceId.NHENTAI, 1, true),
            new SourceDescriptor(futureSource, 3, false)));
        context.getSharedPreferences("source_selection", Context.MODE_PRIVATE)
            .edit().putString("selected_source", futureSource.value()).commit();

        assertEquals(SourceId.NHENTAI, SourceSelectionStore.selected(context, sources, SourceId.NHENTAI));
        assertThrows(IllegalArgumentException.class,
            () -> SourceSelectionStore.select(context, futureSource, sources));
    }

    @Test
    public void rejectsSourcesWithoutAnExploreRoute() {
        assertThrows(IllegalArgumentException.class,
            () -> SourceSelectionStore.select(context, SourceId.of("future_source"), registry()));
    }

    @Test
    public void persistsSourceEnablementSeparatelyFromSelection() {
        SourceDescriptor jm = registry().find(SourceId.JMCOMIC);
        assertTrue(SourceSelectionStore.isEnabled(context, registry(), jm));
        SourceSelectionStore.select(context, SourceId.JMCOMIC, registry());

        SourceSelectionStore.setEnabled(context, registry(), SourceId.JMCOMIC, false);

        assertFalse(SourceSelectionStore.isEnabled(context, registry(), jm));
        assertEquals(SourceId.NHENTAI,
            SourceSelectionStore.selected(context, registry(), SourceId.NHENTAI));
        assertThrows(IllegalArgumentException.class,
            () -> SourceSelectionStore.select(context, SourceId.JMCOMIC, registry()));

        SourceSelectionStore.setEnabled(context, registry(), SourceId.NHENTAI, false);
        assertTrue(SourceSelectionStore.isEnabled(context, registry(), registry().find(SourceId.NHENTAI)));
    }

    private SourceRegistry registry() {
        return BundledSources.registry();
    }
}
