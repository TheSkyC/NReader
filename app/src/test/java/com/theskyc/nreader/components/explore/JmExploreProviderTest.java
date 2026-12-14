// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.explore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.jm.JmBrowseMode;

import org.junit.Test;

import java.util.Arrays;
import java.io.IOException;

public class JmExploreProviderTest {
    @Test
    public void exposesStableSourceSections() {
        assertEquals(Arrays.asList(
            new SourceExploreSection(JmExploreProvider.LATEST_SECTION, R.string.jmcomic_latest),
            new SourceExploreSection(JmExploreProvider.POPULAR_SECTION, R.string.jmcomic_popular)),
            JmExploreProvider.sectionsForSource());
    }

    @Test
    public void mapsBrowseSectionsAndRejectsUnknownValues() {
        assertEquals(JmBrowseMode.LATEST, JmExploreProvider.modeForSection(JmExploreProvider.LATEST_SECTION));
        assertEquals(JmBrowseMode.POPULAR, JmExploreProvider.modeForSection(JmExploreProvider.POPULAR_SECTION));
        assertThrows(IllegalArgumentException.class,
            () -> JmExploreProvider.modeForSection("unknown"));
    }

    @Test
    public void mapsOpaqueContinuationToPositivePageNumbers() throws Exception {
        assertEquals(1, JmExploreProvider.pageFor("1"));
        assertEquals(27, JmExploreProvider.pageFor("27"));
        assertThrows(IOException.class, () -> JmExploreProvider.pageFor(null));
        assertThrows(IOException.class, () -> JmExploreProvider.pageFor("cursor-token"));
        assertThrows(IOException.class, () -> JmExploreProvider.pageFor("0"));
    }

}
