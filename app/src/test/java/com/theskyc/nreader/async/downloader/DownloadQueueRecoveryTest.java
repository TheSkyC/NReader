// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.app.Application;
import android.content.Context;

import androidx.work.ListenableWorker;
import androidx.work.testing.TestWorkerBuilder;

import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class DownloadQueueRecoveryTest {
    private Context context;
    private DatabaseHelper database;

    @Before
    public void setUp() throws IOException {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("Entries.db");
        database = new DatabaseHelper(context);
        database.getWritableDatabase();
        Global.initFromShared(context);
        DownloadTaskStore.restore(null, () -> { });
    }

    @After
    public void tearDown() throws IOException {
        DownloadTaskStore.restore(null, () -> { });
        Global.client = null;
        database.close();
    }

    private void saveTask(int id) {
        GalleryDownloaderV2 task = new GalleryDownloaderV2(context, "Recovery", null, id);
        assertTrue(DownloadTaskStore.saveNow(DownloadTaskStore.generation(), task.snapshot()));
    }

    @Test
    public void workerLoadsQueueBeforeSelectingAndDoesNotReloadRemovedTask() {
        saveTask(701);
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(404).message("Not found").body(ResponseBody.create(null, "{}")).build();
        }).build();
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        assertEquals(1, requests.get());
        GalleryDownloaderV2 task = DownloadQueue.getDownloaders().stream()
            .filter(item -> item.getId() == 701).findFirst().orElseThrow(AssertionError::new);
        assertEquals(GalleryDownloaderV2.Status.FAILED, task.getStatus());
        DownloadQueue.remove(task, false);
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        assertTrue(DownloadQueue.getDownloaders().stream().noneMatch(item -> item.getId() == 701));
        assertEquals(1, requests.get());
    }

    @Test
    public void addingTaskLoadsPersistedQueueFirst() {
        saveTask(702);
        GalleryDownloaderManager added = new GalleryDownloaderManager(context, "New", null, 703);
        assertTrue(DownloadQueue.add(added));
        assertTrue(DownloadQueue.getDownloaders().stream().anyMatch(item -> item.getId() == 702));
        assertTrue(DownloadQueue.getDownloaders().stream().anyMatch(item -> item.getId() == 703));
    }

    @Test
    public void restoreInvalidatesLoadedQueueAndLoadsNewGeneration() throws IOException {
        saveTask(704);
        DownloadTaskStore.loadIntoQueue(context);
        DownloadTaskStore.restore(null, () -> {
            database.getWritableDatabase().delete(DownloadTaskStore.TABLE_NAME, null, null);
            GalleryDownloaderV2 replacement = new GalleryDownloaderV2(context, "Restored", null, 705);
            assertTrue(DownloadTaskStore.saveNow(DownloadTaskStore.generation(), replacement.snapshot()));
        });
        DownloadTaskStore.loadIntoQueue(context);
        assertTrue(DownloadQueue.getDownloaders().stream().noneMatch(item -> item.getId() == 704));
        assertTrue(DownloadQueue.getDownloaders().stream().anyMatch(item -> item.getId() == 705));
    }

    @Test
    public void workerWaitsForBackupRestoreBeforeLoadingNewQueue() throws Exception {
        saveTask(706);
        DownloadTaskStore.loadIntoQueue(context);
        CountDownLatch restoreStarted = new CountDownLatch(1);
        CountDownLatch releaseRestore = new CountDownLatch(1);
        CountDownLatch workerDone = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(404).message("Not found").body(ResponseBody.create(null, "{}")).build();
        }).build();
        Thread restoring = new Thread(() -> {
            try {
                DownloadTaskStore.restore(null, () -> {
                    restoreStarted.countDown();
                    try {
                        if (!releaseRestore.await(5, TimeUnit.SECONDS)) throw new IOException("Restore timed out");
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IOException(exception);
                    }
                    database.getWritableDatabase().delete(DownloadTaskStore.TABLE_NAME, null, null);
                    saveTask(707);
                });
            } catch (Throwable exception) {
                failure.set(exception);
            }
        });
        Thread workerThread = new Thread(() -> {
            try {
                DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
                assertEquals(ListenableWorker.Result.success(), worker.doWork());
            } catch (Throwable exception) {
                failure.set(exception);
            } finally {
                workerDone.countDown();
            }
        });
        restoring.start();
        try {
            assertTrue(restoreStarted.await(5, TimeUnit.SECONDS));
            workerThread.start();
            assertFalse(workerDone.await(200, TimeUnit.MILLISECONDS));
        } finally {
            releaseRestore.countDown();
        }
        restoring.join(5000);
        assertTrue(workerDone.await(5, TimeUnit.SECONDS));
        assertFalse(restoring.isAlive());
        assertNull(failure.get());
        assertEquals(1, requests.get());
        assertTrue(DownloadQueue.getDownloaders().stream().noneMatch(item -> item.getId() == 706));
        assertTrue(DownloadQueue.getDownloaders().stream().anyMatch(item -> item.getId() == 707));
    }

    @Test
    public void workerRetriesWhenDatabaseCannotBeLoaded() {
        android.database.sqlite.SQLiteDatabase saved = com.theskyc.nreader.settings.Database.getDatabase();
        try {
            org.robolectric.util.ReflectionHelpers.setStaticField(com.theskyc.nreader.settings.Database.class, "database", null);
            DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
            assertEquals(ListenableWorker.Result.retry(), worker.doWork());
        } finally {
            org.robolectric.util.ReflectionHelpers.setStaticField(com.theskyc.nreader.settings.Database.class, "database", saved);
        }
    }
}
