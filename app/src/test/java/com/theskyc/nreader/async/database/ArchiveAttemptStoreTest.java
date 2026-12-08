// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import android.app.Application;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;

import com.theskyc.nreader.async.downloader.DownloadQueue;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ArchiveAttemptStoreTest {
    private static final String BINDING = "0123456789abcdef0123456789abcdef";
    private static final String OTHER_BINDING = "abcdef0123456789abcdef0123456789";
    private Context context;
    private DatabaseHelper database;
    private ContentValues task;
    private long generation;

    @Before
    public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DatabaseHelper.DATABASE_NAME);
        database = new DatabaseHelper(context);
        database.getWritableDatabase();
        DownloadTaskStore.restore(null, () -> { });
        generation = DownloadTaskStore.generation();
        task = new GalleryDownloaderV2(context, "Test", null, 923).snapshot();
        task.put("download_mode", "ARCHIVE_ZIP");
        task.put("archive_phase", "QUEUED");
        task.put("archive_total_pages", 1);
        assertTrue(DownloadTaskStore.createNow(generation, task));
    }

    @After
    public void tearDown() throws Exception {
        DownloadTaskStore.restore(null, () -> { });
        database.close();
    }

    private String taskId() {
        return task.getAsString("task_id");
    }

    private void assertAttempt(String state, String attempt) {
        try (Cursor cursor = database.getReadableDatabase().rawQuery(
                "SELECT archive_state, archive_attempt_id, archive_binding FROM DownloadTasks WHERE id_gallery=923", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals(state, cursor.getString(0));
            assertEquals(attempt, cursor.getString(1));
            assertEquals(attempt == null ? null : BINDING, cursor.getString(2));
        }
    }

    @Test
    public void attemptsSurviveSnapshotsAndRequireExplicitRetry() {
        String first = DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), BINDING);
        assertNotNull(first);
        assertNull(DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), BINDING));
        task.put("title", "Stale page task");
        assertFalse(DownloadTaskStore.saveNow(generation, task));
        assertAttempt("REQUESTING", first);
        try (Cursor cursor = database.getReadableDatabase().rawQuery(
                "SELECT title FROM DownloadTasks WHERE id_gallery=923", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("Test", cursor.getString(0));
        }
        assertTrue(DownloadTaskStore.load(context).isEmpty());
        assertTrue(DownloadTaskStore.markArchiveOutcomeUnknown(generation, 923, taskId(), first));
        assertNull(DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), BINDING));
        assertNull(DownloadTaskStore.beginExplicitArchiveRetry(generation, 923, taskId(), first, OTHER_BINDING));
        assertAttempt("UNKNOWN", first);
        String second = DownloadTaskStore.beginExplicitArchiveRetry(generation, 923, taskId(), first, BINDING);
        assertNotNull(second);
        assertNotEquals(first, second);
        assertFalse(DownloadTaskStore.markArchiveOutcomeUnknown(generation, 923, taskId(), first));
        assertNull(DownloadTaskStore.beginExplicitArchiveRetry(generation, 923, taskId(), first, BINDING));
        assertAttempt("REQUESTING", second);
    }

    @Test
    public void replacedOrRestoredTasksRejectOldAttempts() throws Exception {
        String first = DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), BINDING);
        assertNotNull(first);
        assertFalse(DownloadTaskStore.removeNow(generation, 923, taskId()));
        assertAttempt("REQUESTING", first);
        database.getWritableDatabase().delete(DownloadTaskStore.TABLE_NAME, "id_gallery=?", new String[]{"923"});
        ContentValues replacement = new GalleryDownloaderV2(context, "New", null, 923).snapshot();
        assertTrue(DownloadTaskStore.createNow(generation, replacement));
        assertFalse(DownloadTaskStore.markArchiveOutcomeUnknown(generation, 923, taskId(), first));
        assertAttempt("NONE", null);
        DownloadTaskStore.restore(null, () -> { });
        assertNull(DownloadTaskStore.beginArchiveAttempt(generation, 923, replacement.getAsString("task_id"), BINDING));
    }

    @Test
    public void cancelingDetachedZipKeepsItsRetryGuardAcrossRecoveryAndPageDownloads() throws Exception {
        String attempt = DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), BINDING);
        assertNotNull(attempt);
        assertTrue(DownloadTaskStore.markArchiveOutcomeUnknown(generation, 923, taskId(), attempt));
        assertFalse(DownloadTaskStore.removeCanceledArchive(generation, 923, taskId()));
        assertTrue(DownloadTaskStore.markArchiveCancellation(generation, 923, taskId()));
        assertTrue(DownloadTaskStore.removeCanceledArchive(generation, 923, taskId()));
        assertFalse(DownloadTaskStore.markArchiveOutcomeUnknown(generation, 923, taskId(), attempt));

        DownloadTaskStore.restore(null, () -> { });
        generation = DownloadTaskStore.generation();
        DownloadTaskStore.loadIntoQueue(context);
        assertTrue(DownloadQueue.getDownloaders().isEmpty());
        ContentValues pageTask = new GalleryDownloaderV2(context, "Page download", null, 923).snapshot();
        assertTrue(DownloadTaskStore.createNow(generation, pageTask));
        assertAttempt("NONE", null);
        assertTrue(DownloadTaskStore.removeNow(generation, 923, pageTask.getAsString("task_id")));

        ContentValues zipTask = new GalleryDownloaderV2(context, "ZIP download", null, 923).snapshot();
        zipTask.put("download_mode", "ARCHIVE_ZIP");
        zipTask.put("archive_phase", "QUEUED");
        assertTrue(DownloadTaskStore.createNow(generation, zipTask));
        assertEquals("FAILED", zipTask.getAsString("state"));
        assertEquals("ARCHIVE_OUTCOME_UNKNOWN", zipTask.getAsString("failure"));
        assertAttempt("UNKNOWN", attempt);
        String replacementId = zipTask.getAsString("task_id");
        assertNull(DownloadTaskStore.beginArchiveAttempt(generation, 923, replacementId, BINDING));
        assertNull(DownloadTaskStore.beginExplicitArchiveRetry(generation, 923, replacementId, attempt, OTHER_BINDING));
        assertNotNull(DownloadTaskStore.beginExplicitArchiveRetry(generation, 923, replacementId, attempt, BINDING));
    }

    @Test
    public void queueRecoveryMarksInterruptedRequestUnknownWithoutRunningPages() throws Exception {
        String attempt = DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), BINDING);
        assertNotNull(attempt);
        DownloadTaskStore.restore(null, () -> { });
        DownloadTaskStore.loadIntoQueue(context);
        assertAttempt("UNKNOWN", attempt);
        assertEquals(1, DownloadQueue.getDownloaders().size());
        assertEquals(GalleryDownloaderV2.Status.FAILED,
            DownloadQueue.getDownloaders().get(0).getStatus());
        assertEquals(GalleryDownloaderV2.ArchivePhase.REQUEST_OUTCOME_UNKNOWN,
            DownloadQueue.getDownloaders().get(0).getArchivePhase());
        assertNull(DownloadTaskStore.beginArchiveAttempt(DownloadTaskStore.generation(), 923, taskId(), BINDING));
    }

    @Test
    public void unknownArchiveRequiresExplicitRetryBeforeItCanRunAgain() throws Exception {
        String attempt = DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), BINDING);
        assertNotNull(attempt);
        assertTrue(DownloadTaskStore.markArchiveOutcomeUnknown(generation, 923, taskId(), attempt));
        DownloadTaskStore.restore(null, () -> { });
        DownloadTaskStore.loadIntoQueue(context);
        GalleryDownloaderV2 downloader = DownloadQueue.getDownloaders().get(0);
        downloader.retry();
        assertEquals(GalleryDownloaderV2.Status.FAILED, downloader.getStatus());
        assertTrue(downloader.retryArchiveAfterUnknownOutcome());
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
        assertEquals(GalleryDownloaderV2.ArchivePhase.QUEUED, downloader.getArchivePhase());
        assertEquals(1, DownloadQueue.getDownloaders().size());
        try (Cursor cursor = database.getReadableDatabase().rawQuery(
                "SELECT archive_state, archive_phase, failure FROM DownloadTasks WHERE id_gallery=923", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("UNKNOWN", cursor.getString(0));
            assertEquals("QUEUED", cursor.getString(1));
            assertEquals("NONE", cursor.getString(2));
        }
    }

    @Test
    public void pausedUnknownArchiveCanBeExplicitlyRetried() throws Exception {
        String attempt = DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), BINDING);
        assertNotNull(attempt);
        assertTrue(DownloadTaskStore.markArchiveOutcomeUnknown(generation, 923, taskId(), attempt));
        DownloadTaskStore.restore(null, () -> { });
        DownloadTaskStore.loadIntoQueue(context);
        GalleryDownloaderV2 downloader = DownloadQueue.getDownloaders().get(0);
        downloader.setStatus(GalleryDownloaderV2.Status.PAUSED);
        downloader.retry();
        assertEquals(GalleryDownloaderV2.Status.PAUSED, downloader.getStatus());

        assertTrue(downloader.retryArchiveAfterUnknownOutcome());
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
        assertEquals(GalleryDownloaderV2.ArchivePhase.QUEUED, downloader.getArchivePhase());
    }

    @Test
    public void unsettledArchiveAttemptRemainsProtectedUntilItIsCleared() throws Exception {
        GalleryDownloaderV2 downloader = DownloadTaskStore.load(context).get(0).downloader();
        String attempt = DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), BINDING);
        assertNotNull(attempt);
        downloader.setStatus(GalleryDownloaderV2.Status.PAUSED);
        downloader.retry();
        assertEquals(GalleryDownloaderV2.Status.PAUSED, downloader.getStatus());
        assertTrue(DownloadTaskStore.hasUnsettledArchiveAttempt(generation, 923, taskId()));

        assertTrue(DownloadTaskStore.markArchiveOutcomeUnknown(generation, 923, taskId(), attempt));
        downloader.retry();
        assertEquals(GalleryDownloaderV2.Status.PAUSED, downloader.getStatus());
        assertTrue(DownloadTaskStore.hasUnsettledArchiveAttempt(generation, 923, taskId()));
        String retryAttempt = DownloadTaskStore.beginExplicitArchiveRetry(generation, 923, taskId(), attempt, BINDING);
        assertNotNull(retryAttempt);
        assertTrue(DownloadTaskStore.failArchiveAttempt(generation, 923, taskId(), retryAttempt, BINDING));
        assertFalse(DownloadTaskStore.hasUnsettledArchiveAttempt(generation, 923, taskId()));
    }

    @Test
    public void staleAttemptStatusCannotOverwriteExplicitRetry() {
        String first = DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), BINDING);
        assertNotNull(first);
        assertTrue(DownloadTaskStore.updateArchivePhase(generation, 923, taskId(), first, BINDING,
            "TRANSFERRING", 0, 1, "abcdef0123456789abcdef0123456789"));
        assertTrue(DownloadTaskStore.markArchiveOutcomeUnknown(generation, 923, taskId(), first));

        String second = DownloadTaskStore.beginExplicitArchiveRetry(generation, 923, taskId(), first, BINDING);
        assertNotNull(second);
        assertFalse(DownloadTaskStore.updateArchiveTaskStatus(generation, 923, taskId(), first, BINDING,
            "PAUSED", "NONE", "TRANSFERRING", "UNKNOWN"));
        assertTrue(DownloadTaskStore.updateArchivePhase(generation, 923, taskId(), second, BINDING,
            "REQUESTING_ARCHIVE", 0, 1, "0123456789abcdef0123456789abcdef"));

        try (Cursor cursor = database.getReadableDatabase().rawQuery(
                "SELECT state, failure, archive_phase, archive_attempt_id, archive_state, archive_binding "
                    + "FROM DownloadTasks WHERE id_gallery=923", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("NOT_STARTED", cursor.getString(0));
            assertEquals("NONE", cursor.getString(1));
            assertEquals("REQUESTING_ARCHIVE", cursor.getString(2));
            assertEquals(second, cursor.getString(3));
            assertEquals("REQUESTING", cursor.getString(4));
            assertEquals(BINDING, cursor.getString(5));
        }
    }

    @Test
    public void snapshotsCannotWriteAttemptFields() {
        task.put("archive_state", "NONE");
        assertThrows(IllegalArgumentException.class, () -> DownloadTaskStore.saveNow(generation, task));
    }

    @Test
    public void snapshotsCannotWriteAccountBinding() {
        task.put("archive_binding", BINDING);
        assertThrows(IllegalArgumentException.class, () -> DownloadTaskStore.saveNow(generation, task));
    }

    @Test
    public void unboundLegacyAttemptCannotBeRetriedAsCurrentAccount() {
        database.getWritableDatabase().execSQL("UPDATE DownloadTasks SET archive_state='UNKNOWN',"
            + " archive_attempt_id='abcdef0123456789abcdef0123456789' WHERE id_gallery=923");
        assertNull(DownloadTaskStore.beginExplicitArchiveRetry(generation, 923, taskId(), OTHER_BINDING, BINDING));
        assertFalse(DownloadTaskStore.removeNow(generation, 923, taskId()));
    }

    @Test
    public void bindingAlonePreventsPageQueueLoadingAndDeletion() {
        database.getWritableDatabase().execSQL("UPDATE DownloadTasks SET archive_binding=? WHERE id_gallery=923",
            new Object[]{BINDING});
        assertTrue(DownloadTaskStore.load(context).isEmpty());
        assertFalse(DownloadTaskStore.removeNow(generation, 923, taskId()));
        assertNull(DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), OTHER_BINDING));
        assertNotNull(DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), BINDING));
    }
}
