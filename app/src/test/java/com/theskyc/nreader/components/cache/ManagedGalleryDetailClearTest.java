package com.theskyc.nreader.components.cache;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import com.theskyc.nreader.async.database.GalleryDetailCacheStore;
import com.theskyc.nreader.async.database.export.Importer;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.nio.file.Files;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ManagedGalleryDetailClearTest {
    @Test public void clearingDetailsInvalidatesOldRequestsAndKeepsRestoreSnapshots() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        Files.write(Importer.snapshotFile(context).toPath(), new byte[]{1, 2, 3});
        String source = "https://source.example/";
        String detail = "{\"id\":1,\"media_id\":42,\"num_pages\":1,\"title\":{},"
            + "\"cover\":{\"path\":\"galleries/42/cover.jpg\"},"
            + "\"thumbnail\":{\"path\":\"galleries/42/thumb.jpg\"},"
            + "\"pages\":[{\"path\":\"galleries/42/1.jpg\"}],\"tags\":[]}";
        GalleryDetailCacheStore.Request old = GalleryDetailCacheStore.beginRequest(source, "account-a", 1);
        try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(context)) {
            assertTrue(store.save(old, detail, 100));
            GalleryDetailCacheStore.ClearToken token = GalleryDetailCacheStore.markClearPending();
            assertFalse(store.save(old, detail, 101));
            assertTrue(ManagedCacheStorage.clearGalleryDetails(context, token));
            assertFalse(store.save(old, detail, 102));
            GalleryDetailCacheStore.Request current = GalleryDetailCacheStore.beginRequest(source, "account-a", 1);
            try {
                assertNull(store.load(current, 103));
                assertTrue(store.save(current, detail, 104));
            } finally {
                GalleryDetailCacheStore.finishRequest(current);
            }
            assertTrue(Importer.snapshotFile(context).isFile());
        } finally {
            GalleryDetailCacheStore.finishRequest(old);
        }
    }
}
