package com.theskyc.nreader.components.detail;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.source.DirectorySnapshot;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkDetailContent;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.settings.Global;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.RuntimeEnvironment;

import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class NhentaiWorkDetailMapperTest {
    @Before
    public void initializeApplicationSettings() {
        Global.initFromShared(RuntimeEnvironment.getApplication());
    }

    @Test
    public void mapsGalleryToOneDefaultReadingUnit() throws Exception {
        Gallery gallery = gallery(42);
        WorkDetailContent content = NhentaiWorkDetailMapper.toContent(
            new WorkKey(SourceId.NHENTAI, "42"), gallery);

        assertEquals("Fixture", content.title());
        assertEquals(DirectorySnapshot.WorkShape.STANDALONE, content.directory().workShape());
        assertEquals(DirectorySnapshot.Coverage.COMPLETE, content.directory().coverage());
        assertEquals(Collections.singletonList(UnitKey.defaultUnit(content.workKey())),
            Collections.singletonList(content.directory().units().get(0).key()));
        assertEquals(Long.valueOf(2), content.directory().units().get(0).pageCount());
        assertNull(content.summaryFacts());
        assertTrue(content.coverUrl().endsWith("cover-t.png"));
    }

    @Test
    public void rejectsGalleryFromAnotherWork() throws Exception {
        Gallery gallery = gallery(42);
        assertThrows(IllegalArgumentException.class, () -> NhentaiWorkDetailMapper.toContent(
            new WorkKey(SourceId.NHENTAI, "43"), gallery));
    }

    private static Gallery gallery(int id) throws Exception {
        return new Gallery(null, "{\"id\":" + id + ",\"num_pages\":2,"
            + "\"title\":{\"pretty\":\"Fixture\"},"
            + "\"cover\":{\"path\":\"cover.png\",\"thumbnail\":\"cover-t.png\"},"
            + "\"pages\":[{\"path\":\"1.png\",\"thumbnail\":\"1t.png\"},"
            + "{\"path\":\"2.png\",\"thumbnail\":\"2t.png\"}]}", null, false);
    }
}
