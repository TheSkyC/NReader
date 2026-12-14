// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.explore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.jm.JmBrowseMode;

import org.junit.Test;

import java.util.Arrays;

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

}
