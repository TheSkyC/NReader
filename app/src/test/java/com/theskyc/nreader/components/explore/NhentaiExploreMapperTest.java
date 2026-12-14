package com.theskyc.nreader.components.explore;

import static org.junit.Assert.assertEquals;

import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.source.SourceId;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class NhentaiExploreMapperTest {
    @Test
    public void mapsLegacyCardsToSourceQualifiedSummaries() {
        SimpleGallery gallery = SimpleGallery.historyEntry("Fixture", 42);

        com.theskyc.nreader.api.source.SourceWorkSummary summary =
            NhentaiExploreMapper.map(Collections.singletonList(gallery)).get(0);

        assertEquals(SourceId.NHENTAI, summary.key().sourceId());
        assertEquals("42", summary.key().nativeId());
        assertEquals("Fixture", summary.title());
        assertEquals("https://t1.null/", summary.cover().toString());
    }

    @Test
    public void skipsInvalidLegacyIdentities() {
        assertEquals(0, NhentaiExploreMapper.map(Collections.singletonList(null)).size());
    }
}
