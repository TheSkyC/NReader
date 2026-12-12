package com.theskyc.nreader.components.reader;

import android.app.Application;
import android.os.CancellationSignal;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.files.GalleryFolder;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class NhentaiReaderSessionLoaderTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private Gallery gallery() throws Exception {
        return new Gallery(null, "{\"id\":42,\"num_pages\":2,\"title\":{\"pretty\":\"Fixture\"},"
            + "\"pages\":[{\"path\":\"1.png\",\"thumbnail\":\"1t.png\"},"
            + "{\"path\":\"2.png\",\"thumbnail\":\"2t.png\"}]}", null, false);
    }

    @Test
    public void createsDefaultUnitManifestAndUsesLocalFilesBeforeRemotePages() throws Exception {
        Gallery gallery = gallery();
        File directory = temporary.newFolder();
        File localPage = new File(directory, "1.png");
        Files.write(localPage.toPath(), new byte[]{1, 2, 3});
        UnitKey unit = UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI, "42"));

        ReaderSession session = new NhentaiReaderSessionLoader(gallery, new GalleryFolder(directory))
            .load(unit, "Fixture", new CancellationSignal());

        assertEquals(SourceId.NHENTAI, new NhentaiReaderSessionLoader(gallery, null).sourceId());
        assertEquals(unit, session.unitKey());
        assertEquals(2, session.pageCount());
        assertEquals(1L, session.pageAt(0).ordinal());
        assertTrue(session.acquirePage(0, new CancellationSignal()).isLocal());

        assertTrue(localPage.delete());
        ReaderPage remotePage = session.acquirePage(0, new CancellationSignal());
        assertFalse(remotePage.isLocal());
        assertEquals(gallery.getPageUrl(0), remotePage.remoteUri());
    }

    @Test
    public void rejectsOtherUnitsAndHonorsCancellation() throws Exception {
        Gallery gallery = gallery();
        NhentaiReaderSessionLoader loader = new NhentaiReaderSessionLoader(gallery, null);
        UnitKey wrongWork = UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI, "43"));
        UnitKey nativeUnit = UnitKey.nativeUnit(new WorkKey(SourceId.NHENTAI, "42"), "chapter");
        assertThrows(IllegalArgumentException.class,
            () -> loader.load(wrongWork, "Fixture", new CancellationSignal()));
        assertThrows(IllegalArgumentException.class,
            () -> loader.load(nativeUnit, "Fixture", new CancellationSignal()));

        CancellationSignal canceled = new CancellationSignal();
        canceled.cancel();
        assertThrows(android.os.OperationCanceledException.class,
            () -> loader.load(UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI, "42")),
                "Fixture", canceled));
    }
}
