// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.app.Application;
import android.content.Context;

import androidx.work.ListenableWorker;
import androidx.work.Configuration;
import androidx.work.WorkManager;
import androidx.work.testing.TestWorkerBuilder;
import androidx.work.testing.WorkManagerTestInitHelper;

import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.WorkManagerTestScope;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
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
    @Rule public final WorkManagerTestScope workManagerScope = new WorkManagerTestScope();
    private Context context;
    private DatabaseHelper database;
    private ExecutorService workExecutor;

    @Before
    public void setUp() throws IOException {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("Entries.db");
        database = new DatabaseHelper(context);
        database.getWritableDatabase();
        Global.initFromShared(context);
        Global.DOWNLOADFOLDER = context.getCacheDir();
        DownloadTaskStore.restore(null, () -> { });
        workExecutor = Executors.newFixedThreadPool(4);
        WorkManagerTestInitHelper.initializeTestWorkManager(context,
            new Configuration.Builder().setExecutor(workExecutor).build(),
            WorkManagerTestInitHelper.ExecutorsMode.PRESERVE_EXECUTORS);
    }

    @After
    public void tearDown() throws IOException {
        workExecutor.shutdownNow();
        DownloadTaskStore.restore(null, () -> { });
        Global.client = null;
        Global.DOWNLOADFOLDER = null;
        database.close();
    }

    @Test public void contextualCommandRejectsAnUnqueuedTask() throws Exception {
        Gallery gallery = new Gallery(null, "{\"id\":951,\"num_pages\":1,\"title\":{\"pretty\":\"Fixture\"},"
            + "\"pages\":[{\"path\":\"galleries/951/1.png\"}]}", null, false);
        GalleryDownloaderV2 task = new GalleryDownloaderV2(context, gallery, 1, 1);
        AtomicInteger calls = new AtomicInteger();
        assertFalse(DownloadQueue.runIfCurrent(task, () -> calls.incrementAndGet() > 0));
        assertEquals(0, calls.get());
    }

    @Test public void contextualCommandRejectsReplacedTaskAndChangedState() {
        saveTask(952);
        DownloadTaskStore.loadIntoQueue(context, false);
        GalleryDownloaderV2 original = DownloadQueue.getDownloaders().get(0);
        DownloadQueue.replaceAfterRestore(null);
        DownloadTaskStore.loadIntoQueue(context, true);
        GalleryDownloaderV2 replacement = DownloadQueue.getDownloaders().get(0);
        assertNotSame(original, replacement);
        AtomicInteger calls = new AtomicInteger();
        assertFalse(DownloadQueue.runIfCurrent(original, () -> calls.incrementAndGet() > 0));
        assertEquals(0, calls.get());
        replacement.setStatus(GalleryDownloaderV2.Status.FAILED);
        assertFalse(DownloadQueue.runIfCurrent(replacement, replacement::pauseIfRunning));
        assertEquals(GalleryDownloaderV2.Status.FAILED, replacement.getStatus());
        replacement.setStatus(GalleryDownloaderV2.Status.DOWNLOADING);
        assertTrue(DownloadQueue.runIfCurrent(replacement, replacement::pauseIfRunning));
        assertEquals(GalleryDownloaderV2.Status.PAUSED, replacement.getStatus());
    }

    private void saveTask(int id) {
        GalleryDownloaderV2 task = new GalleryDownloaderV2(context, "Recovery", null, id);
        assertTrue(DownloadTaskStore.createNow(DownloadTaskStore.generation(), task.snapshot()));
    }

    private void insertPendingArchiveAttempt() {
        database.getWritableDatabase().execSQL("INSERT INTO DownloadTasks "
            + "(id_gallery, task_id, range_start, range_end, title, state, failure, queue_order, "
            + "download_mode, archive_phase, archive_state, archive_attempt_id) VALUES "
            + "(730, '0123456789abcdef0123456789abcdef', 0, 0, 'Archive', 'PAUSED', 'NONE', 1, "
            + "'ARCHIVE_ZIP', 'REQUESTING_ARCHIVE', 'REQUESTING', 'fedcba9876543210fedcba9876543210')");
    }

    private void insertArchiveAttempt(int id, String phase) {
        database.getWritableDatabase().execSQL("INSERT INTO DownloadTasks "
            + "(id_gallery, task_id, range_start, range_end, title, state, failure, queue_order, "
            + "download_mode, archive_phase, archive_state, archive_attempt_id, archive_binding, archive_staging) VALUES "
            + "(" + id + ", '1123456789abcdef0123456789abcdef', 0, 0, 'Archive', 'DOWNLOADING', 'NONE', 1, "
            + "'ARCHIVE_ZIP', '" + phase + "', 'REQUESTING', 'fedcba9876543210fedcba9876543210', "
            + "'0123456789abcdef0123456789abcdef', 'abcdef0123456789abcdef0123456789')");
    }

    @Test
    public void ordinaryQueueRefreshPreservesInFlightArchiveAttemptUntilRecovery() {
        insertPendingArchiveAttempt();
        DownloadTaskStore.loadIntoQueue(context, false);
        try (android.database.Cursor cursor = database.getReadableDatabase().rawQuery(
                "SELECT archive_state FROM DownloadTasks WHERE id_gallery=730", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("REQUESTING", cursor.getString(0));
        }

        DownloadTaskStore.loadIntoQueue(context, true);
        try (android.database.Cursor cursor = database.getReadableDatabase().rawQuery(
                "SELECT archive_state FROM DownloadTasks WHERE id_gallery=730", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("UNKNOWN", cursor.getString(0));
        }
    }

    @Test
    public void publicationRecoveryDoesNotTurnKnownArchiveResponseIntoUnknown() {
        insertArchiveAttempt(731, "PUBLISHING");
        android.content.ContentValues values = new android.content.ContentValues();
        values.put("metadata", "{\"id\":731,\"num_pages\":1,\"title\":{\"pretty\":\"Archive\"},"
            + "\"pages\":[{\"path\":\"galleries/731/1.jpg\",\"width\":1,\"height\":1}]}");
        assertEquals(1, database.getWritableDatabase().update(DownloadTaskStore.TABLE_NAME, values,
            "id_gallery=?", new String[]{"731"}));
        DownloadTaskStore.loadIntoQueue(context, true);
        try (android.database.Cursor cursor = database.getReadableDatabase().rawQuery(
                "SELECT archive_state, archive_phase FROM DownloadTasks WHERE id_gallery=731", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("REQUESTING", cursor.getString(0));
            assertEquals("PUBLISHING", cursor.getString(1));
        }
        assertEquals(1, DownloadQueue.getDownloaders().size());
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED,
            DownloadQueue.getDownloaders().get(0).getStatus());
        assertEquals(GalleryDownloaderV2.ArchivePhase.PUBLISHING,
            DownloadQueue.getDownloaders().get(0).getArchivePhase());
    }

    @Test
    public void startupReconcilesArchivePublishedBeforeTaskRemoval() {
        GalleryDownloaderV2 completed = new GalleryDownloaderV2(context, "Archive complete", null, 732);
        android.content.ContentValues values = completed.snapshot();
        values.put("download_mode", "ARCHIVE_ZIP");
        values.put("archive_phase", "FINISHED");
        assertTrue(DownloadTaskStore.createNow(DownloadTaskStore.generation(), values));
        android.content.ContentValues settled = new android.content.ContentValues();
        settled.put("archive_state", "NONE");
        settled.putNull("archive_attempt_id");
        settled.putNull("archive_binding");
        settled.put("state", "DOWNLOADING");
        assertEquals(1, database.getWritableDatabase().update(DownloadTaskStore.TABLE_NAME, settled,
            "id_gallery=?", new String[]{"732"}));

        DownloadTaskStore.loadIntoQueue(context);

        assertEquals(0, database.getReadableDatabase().compileStatement(
            "SELECT COUNT(*) FROM DownloadTasks WHERE id_gallery=732").simpleQueryForLong());
        assertTrue(DownloadQueue.getDownloaders().stream().noneMatch(task -> task.getId() == 732));
    }

    @Test
    public void startupReconciliationRemovesCompletedArchiveStagingBeforeTaskDeletion() throws Exception {
        GalleryDownloaderV2 completed = new GalleryDownloaderV2(context, "Archive staging", null, 733);
        android.content.ContentValues values = completed.snapshot();
        values.put("download_mode", "ARCHIVE_ZIP");
        values.put("archive_phase", "FINISHED");
        String stagingId = "0123456789abcdef0123456789abcdef";
        values.put("archive_staging", stagingId);
        assertTrue(DownloadTaskStore.createNow(DownloadTaskStore.generation(), values));
        java.io.File staging = ArchiveTransferClient.stagingDirectory(Global.DOWNLOADFOLDER, stagingId);
        assertTrue(new java.io.File(staging, "archive.zip").createNewFile());
        android.content.ContentValues settled = new android.content.ContentValues();
        settled.put("archive_state", "NONE");
        settled.putNull("archive_attempt_id");
        settled.putNull("archive_binding");
        settled.put("state", "DOWNLOADING");
        assertEquals(1, database.getWritableDatabase().update(DownloadTaskStore.TABLE_NAME, settled,
            "id_gallery=?", new String[]{"733"}));

        DownloadTaskStore.loadIntoQueue(context);

        assertFalse(staging.exists());
        assertEquals(0, database.getReadableDatabase().compileStatement(
            "SELECT COUNT(*) FROM DownloadTasks WHERE id_gallery=733").simpleQueryForLong());
    }

    @Test
    public void archiveManagerQueuesWholeGalleryAsArchiveTask() throws Exception {
        Gallery gallery = new Gallery(context, "{\"id\":730,\"num_pages\":3,"
            + "\"title\":{\"pretty\":\"Archive queue test\"},"
            + "\"cover\":{\"path\":\"galleries/730/cover.png\"},"
            + "\"thumbnail\":{\"path\":\"galleries/730/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/730/1.jpg\",\"width\":1,\"height\":1},"
            + "{\"path\":\"galleries/730/2.jpg\",\"width\":1,\"height\":1},"
            + "{\"path\":\"galleries/730/3.jpg\",\"width\":1,\"height\":1}]}", null, false);
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, gallery, 0, 2, true);
        GalleryDownloaderV2 downloader = manager.downloader();

        assertEquals(GalleryDownloaderV2.DownloadMode.ARCHIVE_ZIP, downloader.getDownloadMode());
        assertEquals(GalleryDownloaderV2.ArchivePhase.QUEUED, downloader.getArchivePhase());
        assertEquals(0, downloader.getStart());
        assertEquals(2, downloader.getEnd());
        assertEquals(3, downloader.getArchiveTotalPages());
        assertTrue(DownloadQueue.add(manager));

        try (android.database.Cursor cursor = database.getReadableDatabase().rawQuery(
            "SELECT range_start, range_end, download_mode, archive_phase, archive_total_pages "
                + "FROM DownloadTasks WHERE id_gallery=730", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals(0, cursor.getInt(0));
            assertEquals(2, cursor.getInt(1));
            assertEquals("ARCHIVE_ZIP", cursor.getString(2));
            assertEquals("QUEUED", cursor.getString(3));
            assertEquals(3, cursor.getInt(4));
        }
    }

    @Test
    public void staleSnapshotsAndRemovalCannotAffectReplacement() throws Exception {
        long generation = DownloadTaskStore.generation();
        GalleryDownloaderV2 oldTask = new GalleryDownloaderV2(context, "Old", null, 709);
        android.content.ContentValues oldSnapshot = oldTask.snapshot();
        assertTrue(DownloadTaskStore.createNow(generation, oldSnapshot));
        database.getWritableDatabase().delete(DownloadTaskStore.TABLE_NAME, "id_gallery=?", new String[]{"709"});
        assertFalse(DownloadTaskStore.saveNow(generation, oldSnapshot));

        GalleryDownloaderV2 replacement = new GalleryDownloaderV2(context, "New", null, 709);
        android.content.ContentValues newSnapshot = replacement.snapshot();
        assertTrue(DownloadTaskStore.createNow(generation, newSnapshot));
        assertFalse(DownloadTaskStore.saveNow(generation, oldSnapshot));
        DownloadTaskStore.remove(generation, 709, oldSnapshot.getAsString("task_id"));
        CountDownLatch flushed = new CountDownLatch(1);
        DownloadTaskStore.execute(flushed::countDown);
        assertTrue(flushed.await(5, TimeUnit.SECONDS));
        try (android.database.Cursor cursor = database.getReadableDatabase().rawQuery(
                "SELECT title, task_id FROM DownloadTasks WHERE id_gallery=709", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("New", cursor.getString(0));
            assertEquals(newSnapshot.getAsString("task_id"), cursor.getString(1));
        }
    }

    @Test
    public void canceledTaskReleasesItsRowBeforeQueuedStorageActionsRun() throws Exception {
        GalleryDownloaderManager original = new GalleryDownloaderManager(context, "Old", null, 710);
        assertTrue(DownloadQueue.add(original));
        CountDownLatch storageBlocked = new CountDownLatch(1);
        CountDownLatch releaseStorage = new CountDownLatch(1);
        CountDownLatch cleanupFinished = new CountDownLatch(1);
        DownloadTaskStore.execute(() -> {
            storageBlocked.countDown();
            try {
                releaseStorage.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            assertTrue(storageBlocked.await(5, TimeUnit.SECONDS));
            original.downloader().cancel(false, cleanupFinished::countDown);
            assertTrue(cleanupFinished.await(5, TimeUnit.SECONDS));
            GalleryDownloaderManager replacement = new GalleryDownloaderManager(context, "New", null, 710);
            assertTrue(DownloadQueue.add(replacement));
            assertTrue(DownloadQueue.getDownloaders().contains(replacement.downloader()));
        } finally {
            releaseStorage.countDown();
        }
        CountDownLatch storageDrained = new CountDownLatch(1);
        DownloadTaskStore.execute(storageDrained::countDown);
        assertTrue(storageDrained.await(5, TimeUnit.SECONDS));
        try (android.database.Cursor cursor = database.getReadableDatabase().rawQuery(
                "SELECT title FROM DownloadTasks WHERE id_gallery=710", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("New", cursor.getString(0));
        }
    }

    private void prepareCompletion(GalleryDownloaderManager manager) throws Exception {
        Field observer = GalleryDownloaderManager.class.getDeclaredField("observer");
        observer.setAccessible(true);
        manager.downloader().removeObserver((DownloadObserver) observer.get(manager));
        Field status = GalleryDownloaderV2.class.getDeclaredField("status");
        status.setAccessible(true);
        status.set(manager.downloader(), GalleryDownloaderV2.Status.DOWNLOADING);
    }

    private void complete(GalleryDownloaderV2 downloader) throws Exception {
        Method method = GalleryDownloaderV2.class.getDeclaredMethod("onEnd");
        method.setAccessible(true);
        method.invoke(downloader);
    }

    @Test
    public void completionTransfersQueueOwnershipBeforeReplacement() throws Exception {
        GalleryDownloaderManager original = new GalleryDownloaderManager(context, "Old", null, 711);
        assertTrue(DownloadQueue.add(original));
        prepareCompletion(original);
        Field lockField = DownloadTaskStore.class.getDeclaredField("storageLock");
        lockField.setAccessible(true);
        Object storageLock = lockField.get(null);
        AtomicReference<Throwable> error = new AtomicReference<>();
        AtomicReference<Boolean> added = new AtomicReference<>();
        GalleryDownloaderManager replacement = new GalleryDownloaderManager(context, "New", null, 711);
        Thread completion = new Thread(() -> {
            try { complete(original.downloader()); } catch (Throwable exception) { error.set(exception); }
        });
        Thread enqueue = new Thread(() -> {
            try { added.set(DownloadQueue.add(replacement)); } catch (Throwable exception) { error.set(exception); }
        });
        synchronized (storageLock) {
            completion.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (completion.getState() != Thread.State.BLOCKED && System.nanoTime() < deadline) Thread.yield();
            assertEquals(Thread.State.BLOCKED, completion.getState());
            enqueue.start();
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (enqueue.getState() != Thread.State.BLOCKED && System.nanoTime() < deadline) Thread.yield();
            assertEquals(Thread.State.BLOCKED, enqueue.getState());
        }
        completion.join(5000);
        enqueue.join(5000);
        assertFalse(completion.isAlive());
        assertFalse(enqueue.isAlive());
        assertNull(error.get());
        assertEquals(Boolean.TRUE, added.get());
        assertTrue(DownloadQueue.getDownloaders().contains(replacement.downloader()));
    }

    @Test
    public void failedCompletionDeletionKeepsTaskForStorageRecovery() throws Exception {
        GalleryDownloaderManager original = new GalleryDownloaderManager(context, "Old", null, 712);
        assertTrue(DownloadQueue.add(original));
        prepareCompletion(original);
        database.getWritableDatabase().execSQL("CREATE TRIGGER reject_task_delete BEFORE DELETE ON DownloadTasks "
            + "BEGIN SELECT RAISE(ABORT, 'injected failure'); END");
        complete(original.downloader());
        assertEquals(GalleryDownloaderV2.Status.FAILED, original.downloader().getStatus());
        assertEquals(DownloadFailure.STORAGE, original.downloader().getFailure());
        assertTrue(DownloadQueue.getDownloaders().contains(original.downloader()));
        try (android.database.Cursor cursor = database.getReadableDatabase().rawQuery(
                "SELECT task_id FROM DownloadTasks WHERE id_gallery=712", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals(original.downloader().snapshot().getAsString("task_id"), cursor.getString(0));
        }
    }

    @Test
    public void failedCancellationDeletionKeepsTaskForStorageRecovery() throws Exception {
        GalleryDownloaderManager original = new GalleryDownloaderManager(context, "Old", null, 713);
        assertTrue(DownloadQueue.add(original));
        database.getWritableDatabase().execSQL("CREATE TRIGGER reject_task_delete BEFORE DELETE ON DownloadTasks "
            + "BEGIN SELECT RAISE(ABORT, 'injected failure'); END");
        CountDownLatch failed = new CountDownLatch(1);
        original.downloader().addObserver(new DownloadObserver() {
            public void triggerStartDownload(GalleryDownloaderV2 task) { }
            public void triggerUpdateProgress(GalleryDownloaderV2 task, int reach, int total) { }
            public void triggerEndDownload(GalleryDownloaderV2 task) { }
            public void triggerCancelDownload(GalleryDownloaderV2 task) { }
            public void triggerPauseDownload(GalleryDownloaderV2 task) { failed.countDown(); }
        });
        original.downloader().cancel(false, null);
        assertTrue(failed.await(5, TimeUnit.SECONDS));
        assertEquals(GalleryDownloaderV2.Status.FAILED, original.downloader().getStatus());
        assertEquals(DownloadFailure.STORAGE, original.downloader().getFailure());
        assertTrue(DownloadQueue.getDownloaders().contains(original.downloader()));
        try (android.database.Cursor cursor = database.getReadableDatabase().rawQuery(
                "SELECT task_id FROM DownloadTasks WHERE id_gallery=713", null)) {
            assertTrue(cursor.moveToFirst());
        }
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
    public void newTaskIsRejectedWhenPersistentQueueReachesCapacity() {
        for (int id = 900; id < 900 + DownloadTaskStore.MAX_QUEUED_TASKS; id++) saveTask(id);

        assertThrows(DownloadTaskStore.QueueFullException.class,
            () -> DownloadQueue.add(new GalleryDownloaderManager(context, "Queue full", null, 999)));
        assertEquals(DownloadTaskStore.MAX_QUEUED_TASKS,
            DownloadTaskStore.load(context).size());
    }

    @Test
    public void rotatedDownloadMovesBehindOtherFetchableTasks() {
        saveTask(910);
        saveTask(911);
        DownloadTaskStore.loadIntoQueue(context, false);

        GalleryDownloaderV2 first = DownloadQueue.fetch().downloader();
        assertEquals(910, first.getId());

        DownloadQueue.rotate(first);

        assertEquals(911, DownloadQueue.fetch().downloader().getId());
        assertEquals(911, DownloadTaskStore.load(context).get(0).downloader().getId());
    }

    @Test
    public void restoreInvalidatesLoadedQueueAndLoadsNewGeneration() throws IOException {
        saveTask(704);
        DownloadTaskStore.loadIntoQueue(context);
        DownloadTaskStore.restore(null, () -> {
            database.getWritableDatabase().delete(DownloadTaskStore.TABLE_NAME, null, null);
            GalleryDownloaderV2 replacement = new GalleryDownloaderV2(context, "Restored", null, 705);
            assertTrue(DownloadTaskStore.createNow(DownloadTaskStore.generation(), replacement.snapshot()));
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

    @Test
    public void startupQueueLoadFailureSchedulesDownloadWorker() throws Exception {
        android.database.sqlite.SQLiteDatabase saved = com.theskyc.nreader.settings.Database.getDatabase();
        try {
            org.robolectric.util.ReflectionHelpers.setStaticField(com.theskyc.nreader.settings.Database.class, "database", null);
            DownloadGalleryV2.loadDownloads(context);
            CountDownLatch storageDrained = new CountDownLatch(1);
            DownloadTaskStore.execute(storageDrained::countDown);
            assertTrue(storageDrained.await(5, TimeUnit.SECONDS));

            assertFalse(WorkManager.getInstance(context)
                .getWorkInfosByTag(DownloadGalleryV2.class.getName()).get(5, TimeUnit.SECONDS).isEmpty());
        } finally {
            org.robolectric.util.ReflectionHelpers.setStaticField(com.theskyc.nreader.settings.Database.class, "database", saved);
        }
    }

    @Test
    public void invalidSavedMetadataKeepsTaskForFreshMetadataFetch() {
        saveTask(714);
        android.content.ContentValues values = new android.content.ContentValues();
        values.put("metadata", "{invalid");
        assertEquals(1, database.getWritableDatabase().update(DownloadTaskStore.TABLE_NAME, values,
            "id_gallery=?", new String[]{"714"}));

        java.util.List<GalleryDownloaderManager> restored = DownloadTaskStore.load(context);
        assertEquals(1, restored.size());
        assertEquals(714, restored.get(0).downloader().getId());
        assertFalse(restored.get(0).downloader().hasData());
    }

    @Test
    public void archiveSnapshotRetainsPagesForPublicationRecovery() throws Exception {
        Gallery gallery = new Gallery(context,
            "{\"id\":735,\"media_id\":\"735\",\"num_pages\":2,"
                + "\"title\":{\"pretty\":\"Archive snapshot\"},"
                + "\"pages\":[{\"path\":\"galleries/735/1.jpg\",\"width\":11,\"height\":12},"
                + "{\"path\":\"galleries/735/2.jpg\",\"width\":13,\"height\":14}]}", null, false);
        GalleryDownloaderV2 task = new GalleryDownloaderV2(context, gallery, 0, 1);
        task.configureArchiveDownload();
        String metadata = task.snapshot().getAsString("metadata");
        Gallery restored = new Gallery(context, metadata, null, false);

        assertNotNull(metadata);
        assertEquals(2, restored.getPageCount());
        assertEquals("https://i1." + com.theskyc.nreader.utility.Utility.getHost()
            + "/galleries/735/1.jpg", restored.getHighPage(0).toString());
        assertEquals(13, restored.getGalleryData().getPage(1).getSize().getWidth());
    }

    @Test
    public void archiveConfigurationRejectsIncompleteGallery() throws Exception {
        Gallery gallery = new Gallery(context,
            "{\"id\":736,\"num_pages\":2,\"title\":{\"pretty\":\"Incomplete archive\"},"
                + "\"pages\":[{\"path\":\"galleries/736/1.jpg\",\"width\":1,\"height\":1}]}", null, false);
        GalleryDownloaderV2 task = new GalleryDownloaderV2(context, gallery, 0, 0);

        assertThrows(IllegalStateException.class, task::configureArchiveDownload);
    }

    @Test
    public void unusableSavedArchiveMetadataBlocksPublicationRecovery() {
        String[] metadata = {
            "{invalid",
            null,
            "{\"id\":999,\"num_pages\":1,\"title\":{\"pretty\":\"Wrong gallery\"},"
                + "\"pages\":[{\"path\":\"galleries/999/1.jpg\",\"width\":1,\"height\":1}]}",
            "{\"id\":734,\"num_pages\":1,\"title\":{\"pretty\":\"Incomplete\"},\"pages\":[]}"
        };
        for (int index = 0; index < metadata.length; index++) {
            int id = 731 + index;
            insertArchiveAttempt(id, index < 2 ? (index == 0 ? "TRANSFERRING" : "VALIDATING") : "PUBLISHING");
            android.content.ContentValues values = new android.content.ContentValues();
            if (metadata[index] == null) values.putNull("metadata");
            else values.put("metadata", metadata[index]);
            assertEquals(1, database.getWritableDatabase().update(DownloadTaskStore.TABLE_NAME, values,
                "id_gallery=?", new String[]{Integer.toString(id)}));
        }

        DownloadTaskStore.loadIntoQueue(context);
        assertEquals(metadata.length, DownloadQueue.getDownloaders().size());
        for (int id = 731; id < 731 + metadata.length; id++) {
            final int galleryId = id;
            GalleryDownloaderV2 restored = DownloadQueue.getDownloaders().stream()
                .filter(task -> task.getId() == galleryId).findFirst().orElseThrow(AssertionError::new);
            assertEquals(GalleryDownloaderV2.Status.FAILED, restored.getStatus());
            assertEquals(DownloadFailure.INVALID_DATA, restored.getFailure());
            assertFalse(restored.hasData());
            assertFalse(restored.canRetry());
            assertTrue(restored.canStop());
            boolean canRetryResume = galleryId < 733;
            assertEquals("archive recovery retry state for " + galleryId,
                canRetryResume, restored.canRetryArchiveResume());
            if (canRetryResume) {
                assertTrue(restored.retryArchiveAfterInvalidResume());
                assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, restored.getStatus());
                assertEquals(DownloadFailure.NONE, restored.getFailure());
                assertEquals(GalleryDownloaderV2.ArchivePhase.QUEUED, restored.getArchivePhase());
                assertTrue(restored.canRetry());
                assertTrue(restored.canStop());
                try (android.database.Cursor cursor = database.getReadableDatabase().rawQuery(
                        "SELECT state, failure, archive_state, archive_phase FROM DownloadTasks WHERE id_gallery=?",
                        new String[]{Integer.toString(galleryId)})) {
                    assertTrue(cursor.moveToFirst());
                    assertEquals("NOT_STARTED", cursor.getString(0));
                    assertEquals("NONE", cursor.getString(1));
                    assertEquals("UNKNOWN", cursor.getString(2));
                    assertEquals("QUEUED", cursor.getString(3));
                }
                continue;
            }
            restored.retry();
            assertEquals(GalleryDownloaderV2.Status.FAILED, restored.getStatus());
            try (android.database.Cursor cursor = database.getReadableDatabase().rawQuery(
                    "SELECT state, failure, archive_state, archive_phase FROM DownloadTasks WHERE id_gallery=?",
                    new String[]{Integer.toString(galleryId)})) {
                assertTrue(cursor.moveToFirst());
                assertEquals("FAILED", cursor.getString(0));
                assertEquals("INVALID_DATA", cursor.getString(1));
                assertEquals("REQUESTING", cursor.getString(2));
                assertEquals("PUBLISHING", cursor.getString(3));
            }
        }
    }

}
