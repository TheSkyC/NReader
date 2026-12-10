package com.theskyc.nreader.components;

import static org.junit.Assert.*;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;

import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.files.GalleryFolder;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.rules.TemporaryFolder;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
public class GalleryReaderPreparationTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private SQLiteDatabase database;
    private GenericGallery ready;
    private ReadingPosition position;
    private GalleryReaderPreparation.Failure failure;
    private final AtomicInteger deliveries = new AtomicInteger();

    @Before public void open() {
        database = SQLiteDatabase.create(null);
        database.execSQL("CREATE TABLE SourceReadingProgress ("
            + "source_id TEXT NOT NULL, native_work_id TEXT NOT NULL, unit_kind TEXT NOT NULL, unit_id TEXT NOT NULL, "
            + "page INT NOT NULL, `offset` REAL NOT NULL DEFAULT 0, updated_at INT NOT NULL, "
            + "PRIMARY KEY (source_id, native_work_id, unit_kind, unit_id))");
        Queries.setDb(database);
    }

    @After public void close() {
        Queries.setDb(null);
        database.close();
    }

    private GalleryReaderPreparation request(LocalGallery gallery) {
        return new GalleryReaderPreparation(RuntimeEnvironment.getApplication(), gallery,
            new GalleryReaderPreparation.Callback() {
                @Override public void onReady(GenericGallery result, GalleryFolder folder, ReadingPosition target) {
                    ready = result;
                    position = target;
                    assertNotNull(folder.getPage(target.page));
                    deliveries.incrementAndGet();
                }
                @Override public void onFailure(GalleryReaderPreparation.Failure result) {
                    failure = result;
                    deliveries.incrementAndGet();
                }
            });
    }

    private LocalGallery local(int id, int... pages) throws Exception {
        File folder = temporary.newFolder();
        if (id > 0) assertTrue(new File(folder, "." + id).createNewFile());
        for (int page : pages) Files.write(new File(folder, page + ".png").toPath(), java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a9ZkAAAAASUVORK5CYII="));
        return new LocalGallery(folder);
    }

    private void await() throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while (deliveries.get() == 0 && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertEquals(1, deliveries.get());
    }

    @Test public void identifiedLocalCopyKeepsSavedPageAndOffset() throws Exception {
        LocalGallery gallery = local(71, 1, 2, 3);
        Queries.ReadingProgressTable.insert(71, new ReadingPosition(3, .4f));
        request(gallery).start(false, false);
        await();
        assertNotNull(ready);
        assertNull(failure);
        assertEquals(3, position.page);
        assertEquals(.4f, position.offset, .001f);
    }

    @Test public void partialCopyDoesNotClampToAnotherLocalPage() throws Exception {
        LocalGallery gallery = local(71, 1, 2);
        Queries.ReadingProgressTable.insert(71, new ReadingPosition(8, .4f));
        request(gallery).start(false, false);
        await();
        assertNull(ready);
        assertEquals(GalleryReaderPreparation.Failure.MISSING_LOCAL_PAGE, failure);
        assertEquals(8, Queries.ReadingProgressTable.fromId(71).page);
    }

    @Test public void unidentifiedLocalCopyCanStillOpen() throws Exception {
        request(local(-1, 1)).start(false, false);
        await();
        assertNotNull(ready);
        assertEquals(1, position.page);
    }

    @Test public void corruptNonemptyLocalPageOffersRecoveryInsteadOfLaunching() throws Exception {
        LocalGallery gallery = local(71, 1);
        Files.write(gallery.getPage(1).toPath(), new byte[]{1, 2, 3});
        request(gallery).start(false, false);
        await();
        assertNull(ready);
        assertEquals(GalleryReaderPreparation.Failure.MISSING_LOCAL_PAGE, failure);
    }

    @Test public void replacedLocalIdentityCannotOpenAsOriginalGallery() throws Exception {
        LocalGallery gallery = local(71, 1);
        assertTrue(new File(gallery.getDirectory(), ".71").delete());
        assertTrue(new File(gallery.getDirectory(), ".72").createNewFile());
        request(gallery).start(false, false);
        await();
        assertNull(ready);
        assertEquals(GalleryReaderPreparation.Failure.SUPERSEDED, failure);
    }

    @Test public void canceledPreparationCannotNavigate() throws Exception {
        GalleryReaderPreparation request = request(local(-1, 1));
        request.cancel();
        request.start(false, false);
        java.util.concurrent.CountDownLatch drained = new java.util.concurrent.CountDownLatch(1);
        com.theskyc.nreader.async.database.ReadingProgress.loadSnapshot(-1, snapshot -> drained.countDown());
        assertTrue(drained.await(5, java.util.concurrent.TimeUnit.SECONDS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, deliveries.get());
    }
}
