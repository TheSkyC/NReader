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
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.settings.Global;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.RuntimeEnvironment;
import com.theskyc.nreader.async.database.DatabaseHelper;

import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class NhentaiWorkDetailMapperTest {
    @Before
    public void initializeApplicationSettings() {
        android.app.Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        DatabaseHelper database = new DatabaseHelper(application);
        Queries.setDb(database.getWritableDatabase());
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
        assertTrue(content.categories().isEmpty());
        assertTrue(content.coverUrl().endsWith("cover-t.png"));
        assertEquals(2, content.previewPages().size());
        assertEquals(1L, content.previewPages().get(0).ordinal());
        assertTrue(content.previewPages().get(0).imageUri().toString().endsWith("1t.png"));
    }

    @Test
    public void keepsGalleryCategoriesSeparateFromSearchTags() throws Exception {
        Gallery gallery = new Gallery(null, "{\"id\":42,\"num_pages\":2,"
            + "\"title\":{\"pretty\":\"Fixture\"},\"tags\":["
            + "{\"id\":1,\"type\":\"artist\",\"name\":\"Artist\"},"
            + "{\"id\":2,\"type\":\"tag\",\"name\":\"Tag\"},"
            + "{\"id\":3,\"type\":\"category\",\"name\":\"Manga\"}],"
            + "\"cover\":{\"path\":\"cover.png\",\"thumbnail\":\"cover-t.png\"},"
            + "\"pages\":[{\"path\":\"1.png\",\"thumbnail\":\"1t.png\"},"
            + "{\"path\":\"2.png\",\"thumbnail\":\"2t.png\"}]}", null, false);
        WorkDetailContent content = NhentaiWorkDetailMapper.toContent(
            new WorkKey(SourceId.NHENTAI, "42"), gallery);

        assertEquals(Collections.singletonList("Artist"), content.contributors());
        assertEquals(Collections.singletonList("Tag"), content.tags());
        assertEquals(Collections.singletonList("Manga"), content.categories());
        assertEquals(2, content.previewPages().size());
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
