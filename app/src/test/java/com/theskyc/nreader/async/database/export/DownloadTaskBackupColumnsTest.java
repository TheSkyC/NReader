// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database.export;

import android.app.Application;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.theskyc.nreader.async.database.DownloadTaskStore;
import java.io.IOException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class DownloadTaskBackupColumnsTest {
    @Test
    public void exportRejectsUnrepresentableArchiveAttempt() {
        try (SQLiteDatabase database = SQLiteDatabase.create(null)) {
            database.execSQL(DownloadTaskStore.CREATE_TABLE);
            database.execSQL("INSERT INTO DownloadTasks (id_gallery, range_start, range_end, title, state, failure,"
                + " queue_order, archive_state, archive_attempt_id) VALUES"
                + " (125, -1, -1, 'Task', 'PAUSED', 'NONE', 1, 'UNKNOWN', '0123456789abcdef0123456789abcdef')");
            assertThrows(IOException.class, () -> BackupTags.exportRows(database, DownloadTaskStore.TABLE_NAME));
        }
    }

    @Test
    public void exportRejectsArchiveBindingWithoutAttempt() {
        try (SQLiteDatabase database = SQLiteDatabase.create(null)) {
            database.execSQL(DownloadTaskStore.CREATE_TABLE);
            database.execSQL("INSERT INTO DownloadTasks (id_gallery, range_start, range_end, title, state, failure,"
                + " queue_order, archive_binding) VALUES"
                + " (125, -1, -1, 'Task', 'PAUSED', 'NONE', 1, '0123456789abcdef0123456789abcdef')");
            assertThrows(IOException.class, () -> BackupTags.exportRows(database, DownloadTaskStore.TABLE_NAME));
        }
    }

    @Test
    public void exportRejectsQueuedArchiveTaskBeforeRequest() {
        try (SQLiteDatabase database = SQLiteDatabase.create(null)) {
            database.execSQL(DownloadTaskStore.CREATE_TABLE);
            database.execSQL("INSERT INTO DownloadTasks (id_gallery, range_start, range_end, title, state, failure,"
                + " queue_order, download_mode, archive_phase) VALUES"
                + " (126, 0, 2, 'Queued archive', 'NOT_STARTED', 'NONE', 1, 'ARCHIVE_ZIP', 'QUEUED')");
            assertThrows(IOException.class, () -> BackupTags.exportRows(database, DownloadTaskStore.TABLE_NAME));
        }
    }

    @Test
    public void exportRetainsPortableTaskFieldsWithoutLocalClockIdentity() throws Exception {
        try (SQLiteDatabase database = SQLiteDatabase.create(null)) {
            database.execSQL(DownloadTaskStore.CREATE_TABLE);
            database.execSQL("INSERT INTO DownloadTasks (id_gallery, range_start, range_end, title, state, failure,"
                + " queue_order, retry_at, retry_duration, retry_boot, retry_installation, metadata_attempts, attempt_in_flight)"
                + " VALUES (123, -1, -1, 'Task', 'PAUSED', 'RATE_LIMIT', 1, 60000, 30000, 7, 'local-id', 4, 1)");
            try (Cursor cursor = BackupTags.exportRows(database, DownloadTaskStore.TABLE_NAME)) {
                assertTrue(cursor.moveToFirst());
                assertEquals(60000, cursor.getLong(cursor.getColumnIndexOrThrow("retry_at")));
                assertEquals(3, cursor.getInt(cursor.getColumnIndexOrThrow("metadata_attempts")));
                assertEquals(-1, cursor.getColumnIndex("retry_duration"));
                assertEquals(-1, cursor.getColumnIndex("retry_elapsed_deadline"));
                assertEquals(-1, cursor.getColumnIndex("retry_boot"));
                assertEquals(-1, cursor.getColumnIndex("retry_installation"));
                assertEquals(-1, cursor.getColumnIndex("attempt_in_flight"));
                assertEquals(-1, cursor.getColumnIndex("task_id"));
            }
        }
    }

    @Test
    public void exportReturnsOnlyThePageReservation() throws Exception {
        try (SQLiteDatabase database = SQLiteDatabase.create(null)) {
            database.execSQL(DownloadTaskStore.CREATE_TABLE);
            database.execSQL("INSERT INTO DownloadTasks (id_gallery, range_start, range_end, title, state, failure,"
                + " queue_order, metadata_attempts, page_attempts, attempt_in_flight)"
                + " VALUES (124, -1, -1, 'Task', 'DOWNLOADING', 'NONE', 1, 2, 4, 2)");
            try (Cursor cursor = BackupTags.exportRows(database, DownloadTaskStore.TABLE_NAME)) {
                assertTrue(cursor.moveToFirst());
                assertEquals(2, cursor.getInt(cursor.getColumnIndexOrThrow("metadata_attempts")));
                assertEquals(3, cursor.getInt(cursor.getColumnIndexOrThrow("page_attempts")));
            }
        }
    }
}
