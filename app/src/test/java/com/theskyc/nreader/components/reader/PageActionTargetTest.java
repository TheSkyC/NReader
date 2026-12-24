package com.theskyc.nreader.components.reader;

import android.app.Application;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.async.database.GalleryStateRepository;
import com.theskyc.nreader.files.GalleryFolder;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.File;
import java.nio.file.Files;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class PageActionTargetTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private Gallery gallery() throws Exception {
        return new Gallery(null, "{\"id\":42,\"num_pages\":2,\"title\":{\"pretty\":\"Fixture\"},"
            + "\"pages\":[{\"path\":\"1.png\",\"thumbnail\":\"1t.png\"},"
            + "{\"path\":\"2.png\",\"thumbnail\":\"2t.png\"}]}", null, false);
    }

    @Test public void capturesLogicalPageAndNeverFallsBackFromMissingLocalSource() throws Exception {
        Gallery gallery = gallery();
        PageActionTarget online = new PageActionTarget(gallery, null, 2);
        assertEquals(2, online.page);
        assertEquals(gallery.getHighPage(1), online.source);
        assertEquals(gallery.sharePageUrl(1), online.link);
        File folder = temporary.newFolder();
        Files.write(new File(folder, "1.png").toPath(), new byte[]{1});
        PageActionTarget missing = new PageActionTarget(gallery, new GalleryFolder(folder), 2);
        missing.captureSource();
        assertNull(missing.source);
        assertFalse(missing.sourceAvailable());
        assertThrows(IllegalArgumentException.class, () -> new PageActionTarget(gallery, null, 0));
        assertThrows(IllegalArgumentException.class, () -> new PageActionTarget(gallery, null, 3));
    }

    @Test public void originalSourceIgnoresThumbnailDisplayPolicy() throws Exception {
        com.theskyc.nreader.settings.Global.initFromShared(org.robolectric.RuntimeEnvironment.getApplication());
        org.robolectric.util.ReflectionHelpers.setStaticField(com.theskyc.nreader.settings.Global.class,
            "usageWifi", com.theskyc.nreader.settings.Global.DataUsageType.THUMBNAIL);
        com.theskyc.nreader.utility.network.NetworkUtil.setType(
            com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.WIFI);
        try {
            Gallery gallery = gallery();
            assertEquals(gallery.getLowPage(1), gallery.getPageUrl(1));
            assertNotEquals(gallery.getLowPage(1), gallery.getHighPage(1));
            assertEquals(gallery.getHighPage(1), new PageActionTarget(gallery, null, 2).source);
        } finally {
            com.theskyc.nreader.settings.Global.initFromShared(org.robolectric.RuntimeEnvironment.getApplication());
            com.theskyc.nreader.utility.network.NetworkUtil.setType(
                com.theskyc.nreader.utility.network.NetworkUtil.ConnectionType.UNKNOWN);
        }
    }

    @Test public void replacedSourceInvalidatesExportButUnrelatedChangesPreservePageIdentity() throws Exception {
        File folder = temporary.newFolder();
        File file = new File(folder, "2.png");
        Files.write(file.toPath(), new byte[]{1, 2});
        PageActionTarget target = new PageActionTarget(gallery(), new GalleryFolder(folder), 2);
        target.captureSource();
        assertTrue(target.sourceAvailable());
        Files.write(new File(folder, "other.part").toPath(), new byte[]{0});
        assertTrue(target.sourceAvailable());
        Files.move(file.toPath(), new File(folder, "previous.png").toPath());
        Files.write(file.toPath(), new byte[]{3, 4});
        assertFalse(target.sourceAvailable());
        PageActionTarget fresh = new PageActionTarget(gallery(), new GalleryFolder(folder), 2);
        fresh.captureSource();
        assertTrue(fresh.sourceAvailable());
        GalleryStateRepository.invalidateLocalFiles();
        assertTrue(fresh.isCurrent());
        assertTrue(fresh.sourceAvailable());
    }
}
