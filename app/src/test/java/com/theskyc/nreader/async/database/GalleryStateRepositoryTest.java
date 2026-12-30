// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import android.app.Application;
import android.os.Looper;

import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.files.LocalDownloadState;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class GalleryStateRepositoryTest {
    private DatabaseHelper helper;
    private File root;

    @Before
    public void setUp() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        helper = new DatabaseHelper(application);
        helper.getWritableDatabase();
        root = Files.createTempDirectory(application.getCacheDir().toPath(), "state-test").toFile();
        Global.DOWNLOADFOLDER = root;
        GalleryStateRepository.invalidateLocalFiles();
    }

    @After
    public void tearDown() {
        helper.close();
        Global.recursiveDelete(root);
        Global.DOWNLOADFOLDER = null;
        GalleryStateRepository.invalidateLocalFiles();
    }

    @Test
    public void mutationsRefreshIndependentPersonalFacts() throws Exception {
        helper.getWritableDatabase().execSQL("INSERT INTO Favorite VALUES (123, 1)");
        helper.getWritableDatabase().execSQL("INSERT INTO Status VALUES ('Custom reading', 12345)");
        helper.getWritableDatabase().execSQL("INSERT INTO StatusManga VALUES (123, 'Custom reading', 1)");
        Queries.ReadingProgressTable.insert(123, new ReadingPosition(8, 0.25f));
        GalleryState first = load(123, root);
        assertTrue(first.favorite);
        assertEquals("Custom reading", first.statusName);
        assertEquals(8, first.position.page);
        assertEquals(LocalDownloadState.UNVERIFIED, first.local);
        Queries.FavoriteTable.removeFavorite(123);
        Queries.StatusMangaTable.remove(123);
        GalleryState second = load(123, root);
        assertFalse(second.favorite);
        assertNull(second.statusName);
        assertEquals(8, second.position.page);
    }

    @Test
    public void unavailableConfiguredStorageIsUnverified() throws Exception {
        Global.DOWNLOADFOLDER = new File(root, "unavailable-volume/Download");
        GalleryStateRepository.invalidateLocalFiles();
        GalleryState state = load(123, null);
        assertEquals(LocalDownloadState.UNVERIFIED, state.local);
        assertFalse(state.hasLocalFiles);
        assertEquals(0, state.expectedPages);
    }

    @Test
    public void cardStateArrivesBeforeDownloadIntegrityScan() throws Exception {
        File gallery = new File(root, "gallery");
        assertTrue(gallery.mkdir());
        Files.write(new File(gallery, ".nomedia").toPath(), "{\"num_pages\":3}".getBytes(StandardCharsets.UTF_8));
        helper.getWritableDatabase().execSQL("INSERT INTO Favorite VALUES (123, 1)");

        AtomicReference<GalleryState> first = new AtomicReference<>();
        AtomicReference<GalleryState> resolved = new AtomicReference<>();
        AtomicInteger callbacks = new AtomicInteger();
        GalleryStateRepository.loadForCard(RuntimeEnvironment.getApplication(), 123, gallery, state -> {
            if (callbacks.getAndIncrement() == 0) first.set(state);
            if (state.integrityResolved) resolved.set(state);
        });

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while ((first.get() == null || resolved.get() == null) && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }

        assertNotNull("Expected the card's personal state before file verification", first.get());
        assertTrue(first.get().favorite);
        assertEquals(3, first.get().expectedPages);
        assertFalse(first.get().integrityResolved);
        assertNotNull("Expected the download integrity result", resolved.get());
        assertEquals(LocalDownloadState.PARTIAL, resolved.get().local);
    }

    private GalleryState load(int id, File directory) throws Exception {
        AtomicReference<GalleryState> state = new AtomicReference<>();
        GalleryStateRepository.load(RuntimeEnvironment.getApplication(), id, directory, state::set);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (state.get() == null && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertNotNull("Expected gallery state callback", state.get());
        return state.get();
    }
}
