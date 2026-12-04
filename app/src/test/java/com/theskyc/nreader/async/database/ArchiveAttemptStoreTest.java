// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import android.app.Application;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;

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
    public void queueRecoveryMarksInterruptedRequestUnknownWithoutRunningPages() throws Exception {
        String attempt = DownloadTaskStore.beginArchiveAttempt(generation, 923, taskId(), BINDING);
        assertNotNull(attempt);
        DownloadTaskStore.restore(null, () -> { });
        DownloadTaskStore.loadIntoQueue(context);
        assertAttempt("UNKNOWN", attempt);
        assertTrue(com.theskyc.nreader.async.downloader.DownloadQueue.getDownloaders().isEmpty());
        assertNull(DownloadTaskStore.beginArchiveAttempt(DownloadTaskStore.generation(), 923, taskId(), BINDING));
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
