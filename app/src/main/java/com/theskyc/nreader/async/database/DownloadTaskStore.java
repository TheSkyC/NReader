// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import androidx.annotation.Nullable;

import com.theskyc.nreader.async.downloader.DownloadQueue;
import com.theskyc.nreader.async.downloader.ArchiveTransferClient;
import com.theskyc.nreader.async.downloader.GalleryDownloaderManager;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public final class DownloadTaskStore {
    public static final int MAX_QUEUED_TASKS = 32;
    public static final class QueueFullException extends IllegalStateException {
        public QueueFullException() {
            super("Download queue is full");
        }
    }
    public static final String TABLE_NAME = "DownloadTasks";
    private static final String CANCELED_ARCHIVES = "CanceledArchiveAttempts";
    static final String CREATE_CANCELED_ARCHIVES = "CREATE TABLE IF NOT EXISTS " + CANCELED_ARCHIVES
        + " (id_gallery INTEGER PRIMARY KEY CHECK(id_gallery > 0),"
        + " archive_attempt_id TEXT NOT NULL CHECK(length(archive_attempt_id)=32),"
        + " archive_binding TEXT CHECK(archive_binding IS NULL OR length(archive_binding)=32));";
    public static final String CREATE_TABLE = "CREATE TABLE IF NOT EXISTS DownloadTasks ("
        + "id_gallery INTEGER NOT NULL PRIMARY KEY CHECK(id_gallery > 0),"
        + "task_id TEXT NOT NULL DEFAULT '' CHECK(length(task_id) IN (0, 32)),"
        + "range_start INTEGER NOT NULL CHECK(range_start >= -1 AND range_start < 10000),"
        + "range_end INTEGER NOT NULL CHECK(range_end >= -1 AND range_end < 10000),"
        + "title TEXT NOT NULL, thumbnail TEXT, metadata TEXT, target_path TEXT, repair_pages TEXT,"
        + "state TEXT NOT NULL CHECK(state IN ('NOT_STARTED','DOWNLOADING','PAUSED','FAILED')),"
        + "failure TEXT NOT NULL, queue_order INTEGER NOT NULL,"
        + "revision INTEGER NOT NULL DEFAULT 0 CHECK(revision >= 0),"
        + "metadata_attempts INTEGER NOT NULL DEFAULT 0 CHECK(metadata_attempts BETWEEN 0 AND 4),"
        + "page_number INTEGER NOT NULL DEFAULT -1 CHECK(page_number BETWEEN -1 AND 10000),"
        + "page_attempts INTEGER NOT NULL DEFAULT 0 CHECK(page_attempts BETWEEN 0 AND 4),"
        + "attempt_in_flight INTEGER NOT NULL DEFAULT 0 CHECK(attempt_in_flight BETWEEN 0 AND 2),"
        + "download_mode TEXT NOT NULL DEFAULT 'PAGES' CHECK(download_mode IN ('PAGES','ARCHIVE_ZIP')),"
        + "archive_phase TEXT NOT NULL DEFAULT 'NONE' CHECK(archive_phase IN ('NONE','QUEUED','WAITING_QUOTA','REQUESTING_ARCHIVE','TRANSFERRING','VALIDATING','PUBLISHING','FINISHED','PAUSED','FAILED','CANCELED','REQUEST_OUTCOME_UNKNOWN')),"
        + "archive_429_retries INTEGER NOT NULL DEFAULT 0 CHECK(archive_429_retries BETWEEN 0 AND 1),"
        + "archive_staging TEXT CHECK(archive_staging IS NULL OR length(archive_staging)=32),"
        + "archive_verified_pages INTEGER NOT NULL DEFAULT 0 CHECK(archive_verified_pages >= 0),"
        + "archive_total_pages INTEGER NOT NULL DEFAULT 0 CHECK(archive_total_pages >= 0),"
        + "archive_state TEXT NOT NULL DEFAULT 'NONE' CHECK(archive_state IN ('NONE','REQUESTING','UNKNOWN')),"
        + "archive_attempt_id TEXT CHECK(archive_attempt_id IS NULL OR length(archive_attempt_id)=32),"
        + "archive_binding TEXT CHECK(archive_binding IS NULL OR length(archive_binding)=32),"
        + "archive_cancel_requested INTEGER NOT NULL DEFAULT 0 CHECK(archive_cancel_requested IN (0,1)),"
        + "retry_at INTEGER NOT NULL DEFAULT 0 CHECK(retry_at >= 0),"
        + "retry_duration INTEGER NOT NULL DEFAULT 0 CHECK(retry_duration >= 0),"
        + "retry_elapsed_start INTEGER NOT NULL DEFAULT 0 CHECK(retry_elapsed_start >= 0),"
        + "retry_elapsed_deadline INTEGER NOT NULL DEFAULT 0 CHECK(retry_elapsed_deadline >= 0),"
        + "retry_boot INTEGER NOT NULL DEFAULT -1 CHECK(retry_boot >= -1),"
        + "retry_installation TEXT);";
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Object storageLock = new Object();
    private static final Object hydrationLock = new Object();
    private static final AtomicLong generation = new AtomicLong();
    private static long loadedGeneration = -1;
    private static long recoveredGeneration = -1;

    private DownloadTaskStore() {}

    public static long generation() {
        return generation.get();
    }

    public static void execute(Runnable action) {
        executor.execute(action);
    }

    public static boolean createNow(long epoch, ContentValues values) {
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            SQLiteDatabase db = Database.getDatabase();
            if (db == null || !db.isOpen()) throw new IllegalStateException("Download task database is unavailable");
            requireIdentity(values);
            String galleryId = values.getAsString("id_gallery");
            try (Cursor existing = db.query(TABLE_NAME, new String[]{"id_gallery"},
                "id_gallery=?", new String[]{galleryId}, null, null, null)) {
                if (!existing.moveToFirst()) {
                    try (Cursor count = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_NAME, null)) {
                        if (count.moveToFirst() && count.getLong(0) >= MAX_QUEUED_TASKS)
                            throw new QueueFullException();
                    }
                }
            }
            if (!"ARCHIVE_ZIP".equals(values.getAsString("download_mode")))
                return db.insertWithOnConflict(TABLE_NAME, null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1;
            db.beginTransaction();
            try {
                try (Cursor canceled = db.query(CANCELED_ARCHIVES, new String[]{"archive_attempt_id", "archive_binding"},
                    "id_gallery=?", new String[]{galleryId}, null, null, null)) {
                    if (canceled.moveToFirst()) {
                        values.put("archive_attempt_id", canceled.getString(0));
                        values.put("archive_binding", canceled.getString(1));
                        values.put("archive_state", "UNKNOWN");
                        values.put("archive_phase", "REQUEST_OUTCOME_UNKNOWN");
                        values.put("state", "FAILED");
                        values.put("failure", "ARCHIVE_OUTCOME_UNKNOWN");
                    }
                }
                if (db.insertWithOnConflict(TABLE_NAME, null, values, SQLiteDatabase.CONFLICT_IGNORE) == -1)
                    return false;
                db.delete(CANCELED_ARCHIVES, "id_gallery=?", new String[]{galleryId});
                db.setTransactionSuccessful();
                return true;
            } finally {
                db.endTransaction();
            }
        }
    }

    public static long moveToQueueEnd(long epoch, int id, String taskId) {
        if (id <= 0 || taskId == null || !taskId.matches("[0-9a-f]{32}")) return -1;
        synchronized (storageLock) {
            if (epoch != generation.get()) return -1;
            SQLiteDatabase db = Database.getDatabase();
            if (db == null || !db.isOpen()) return -1;
            db.beginTransaction();
            try {
                String selection = "id_gallery=? AND task_id=? AND state='NOT_STARTED'"
                    + " AND download_mode='PAGES' AND archive_state='NONE'"
                    + " AND archive_attempt_id IS NULL AND archive_binding IS NULL";
                String[] identity = {Integer.toString(id), taskId};
                try (Cursor current = db.query(TABLE_NAME, new String[]{"id_gallery"},
                    selection, identity, null, null, null)) {
                    if (!current.moveToFirst()) return -1;
                }
                long maximum;
                try (Cursor cursor = db.rawQuery("SELECT COALESCE(MAX(queue_order), -1) FROM " + TABLE_NAME, null)) {
                    if (!cursor.moveToFirst()) return -1;
                    maximum = cursor.getLong(0);
                }
                if (maximum == Long.MAX_VALUE) {
                    List<String[]> identities = new ArrayList<>();
                    try (Cursor cursor = db.query(TABLE_NAME, new String[]{"id_gallery", "task_id"},
                        null, null, null, null, "queue_order, id_gallery")) {
                        while (cursor.moveToNext())
                            identities.add(new String[]{cursor.getString(0), cursor.getString(1)});
                    }
                    ContentValues order = new ContentValues();
                    for (int index = 0; index < identities.size(); index++) {
                        order.put("queue_order", index);
                        db.update(TABLE_NAME, order, "id_gallery=? AND task_id=?", identities.get(index));
                    }
                    maximum = identities.size() - 1L;
                }
                long nextOrder = maximum + 1;
                ContentValues values = new ContentValues();
                values.put("queue_order", nextOrder);
                if (db.update(TABLE_NAME, values, selection, identity) != 1) return -1;
                db.setTransactionSuccessful();
                return nextOrder;
            } finally {
                db.endTransaction();
            }
        }
    }

    public static boolean replaceRejectedArchive(long epoch, String taskId, ContentValues pages) {
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            requireIdentity(pages);
            SQLiteDatabase db = Database.getDatabase();
            if (db == null || !db.isOpen()) throw new IllegalStateException("Download task database is unavailable");
            return db.update(TABLE_NAME, pages,
                "id_gallery=? AND task_id=? AND download_mode='ARCHIVE_ZIP' AND state='FAILED'"
                    + " AND failure='AUTHENTICATION' AND archive_state='NONE'"
                    + " AND archive_attempt_id IS NULL AND archive_binding IS NULL",
                new String[]{pages.getAsString("id_gallery"), taskId}) == 1;
        }
    }

    public static boolean saveNow(long epoch, ContentValues values) {
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            SQLiteDatabase db = Database.getDatabase();
            if (db == null || !db.isOpen()) throw new IllegalStateException("Download task database is unavailable");
            requireIdentity(values);
            String[] identity = {values.getAsString("id_gallery"), values.getAsString("task_id")};
            String selection = "id_gallery=? AND task_id=? AND archive_state='NONE'"
                + " AND archive_attempt_id IS NULL AND archive_binding IS NULL";
            try (Cursor cursor = db.query(TABLE_NAME, new String[]{"revision"}, selection, identity, null, null, null)) {
                if (!cursor.moveToFirst()) return false;
                if (cursor.getLong(0) > values.getAsLong("revision")) return true;
            }
            return db.update(TABLE_NAME, values, selection, identity) == 1;
        }
    }

    private static void requireIdentity(ContentValues values) {
        String taskId = values.getAsString("task_id");
        if (values.getAsLong("id_gallery") == null || values.getAsLong("revision") == null
            || taskId == null || !taskId.matches("[0-9a-f]{32}")
            || values.containsKey("archive_state") || values.containsKey("archive_attempt_id")
            || values.containsKey("archive_binding"))
            throw new IllegalArgumentException("Invalid download task identity");
    }

    @Nullable
    public static String beginArchiveAttempt(long epoch, int id, String taskId, String binding) {
        String attemptId = java.util.UUID.randomUUID().toString().replace("-", "");
        requireArchiveIdentity(id, taskId, attemptId);
        requireArchiveBinding(binding);
        synchronized (storageLock) {
            if (epoch != generation.get()) return null;
            ContentValues values = new ContentValues();
            values.put("archive_state", "REQUESTING");
            values.put("archive_attempt_id", attemptId);
            values.put("archive_binding", binding);
            values.put("archive_phase", "REQUESTING_ARCHIVE");
            return Database.getDatabase().update(TABLE_NAME, values,
                "id_gallery=? AND task_id=? AND archive_cancel_requested=0 AND archive_state='NONE' AND archive_attempt_id IS NULL"
                    + " AND (archive_binding IS NULL OR archive_binding=?)",
                new String[]{Integer.toString(id), taskId, binding}) == 1 ? attemptId : null;
        }
    }

    public static boolean markArchiveOutcomeUnknown(long epoch, int id, String taskId, String attemptId) {
        requireArchiveIdentity(id, taskId, attemptId);
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            ContentValues values = new ContentValues();
            values.put("archive_state", "UNKNOWN");
            values.put("archive_phase", "REQUEST_OUTCOME_UNKNOWN");
            return Database.getDatabase().update(TABLE_NAME, values,
                "id_gallery=? AND task_id=? AND archive_attempt_id=? AND archive_state='REQUESTING'",
                new String[]{Integer.toString(id), taskId, attemptId}) == 1;
        }
    }

    public static boolean markInvalidArchiveResumeUnknown(long epoch, int id, String taskId,
                                                          String attemptId, String phase) {
        requireArchiveIdentity(id, taskId, attemptId);
        if (!"TRANSFERRING".equals(phase) && !"VALIDATING".equals(phase)) return false;
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            ContentValues values = new ContentValues();
            values.put("state", "FAILED");
            values.put("failure", "ARCHIVE_OUTCOME_UNKNOWN");
            values.put("archive_state", "UNKNOWN");
            values.put("archive_phase", "REQUEST_OUTCOME_UNKNOWN");
            return Database.getDatabase().update(TABLE_NAME, values,
                "id_gallery=? AND task_id=? AND archive_attempt_id=? AND archive_state='REQUESTING' AND archive_phase=?",
                new String[]{Integer.toString(id), taskId, attemptId, phase}) == 1;
        }
    }

    public static boolean failArchiveAttempt(long epoch, int id, String taskId, String attemptId,
                                             String binding) {
        requireArchiveIdentity(id, taskId, attemptId);
        requireArchiveBinding(binding);
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            ContentValues values = new ContentValues();
            values.put("archive_state", "NONE");
            values.putNull("archive_attempt_id");
            values.putNull("archive_binding");
            values.put("archive_phase", "FAILED");
            return Database.getDatabase().update(TABLE_NAME, values,
                "id_gallery=? AND task_id=? AND archive_attempt_id=? AND archive_binding=? AND archive_state='REQUESTING'",
                new String[]{Integer.toString(id), taskId, attemptId, binding}) == 1;
        }
    }

    public static boolean isArchiveAttemptCurrent(long epoch, int id, String taskId, String attemptId,
                                                  String binding) {
        requireArchiveIdentity(id, taskId, attemptId);
        requireArchiveBinding(binding);
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            SQLiteDatabase db = Database.getDatabase();
            if (db == null || !db.isOpen()) return false;
            try (Cursor cursor = db.query(TABLE_NAME, new String[]{"id_gallery"},
                "id_gallery=? AND task_id=? AND archive_attempt_id=? AND archive_binding=? AND archive_state='REQUESTING'",
                new String[]{Integer.toString(id), taskId, attemptId, binding}, null, null, null)) {
                return cursor.moveToFirst();
            }
        }
    }

    @Nullable
    public static String archiveAttemptBinding(long epoch, int id, String taskId, String attemptId) {
        if (id <= 0 || taskId == null || !taskId.matches("[0-9a-f]{32}")
            || attemptId == null || !attemptId.matches("[0-9a-f]{32}")) return null;
        synchronized (storageLock) {
            if (epoch != generation.get()) return null;
            SQLiteDatabase db = Database.getDatabase();
            if (db == null || !db.isOpen()) return null;
            try (Cursor cursor = db.query(TABLE_NAME, new String[]{"archive_binding"},
                "id_gallery=? AND task_id=? AND archive_attempt_id=? AND archive_state IN ('REQUESTING','UNKNOWN')",
                new String[]{Integer.toString(id), taskId, attemptId}, null, null, null)) {
                if (!cursor.moveToFirst() || cursor.isNull(0)) return null;
                String binding = cursor.getString(0);
                return binding.matches("[0-9a-f]{32}") ? binding : null;
            }
        }
    }

    @Nullable
    public static String beginExplicitArchiveRetry(long epoch, int id, String taskId, String previousAttemptId,
                                                    String binding) {
        requireArchiveIdentity(id, taskId, previousAttemptId);
        requireArchiveBinding(binding);
        String attemptId = java.util.UUID.randomUUID().toString().replace("-", "");
        synchronized (storageLock) {
            if (epoch != generation.get()) return null;
            ContentValues values = new ContentValues();
            values.put("archive_state", "REQUESTING");
            values.put("archive_attempt_id", attemptId);
            values.put("archive_phase", "REQUESTING_ARCHIVE");
            return Database.getDatabase().update(TABLE_NAME, values,
                "id_gallery=? AND task_id=? AND archive_attempt_id=? AND archive_state='UNKNOWN' AND archive_binding=?"
                    + " AND archive_cancel_requested=0",
                new String[]{Integer.toString(id), taskId, previousAttemptId, binding}) == 1 ? attemptId : null;
        }
    }

    private static void requireArchiveIdentity(int id, String taskId, String attemptId) {
        if (id <= 0 || taskId == null || !taskId.matches("[0-9a-f]{32}")
            || attemptId == null || !attemptId.matches("[0-9a-f]{32}"))
            throw new IllegalArgumentException("Invalid archive attempt identity");
    }

    private static void requireArchiveBinding(String binding) {
        if (binding == null || !binding.matches("[0-9a-f]{32}"))
            throw new IllegalArgumentException("Invalid archive account binding");
    }

    public static boolean updateArchivePhase(long epoch, int id, String taskId, String attemptId,
                                             String binding, String phase, int verifiedPages, int totalPages,
                                             String staging) {
        requireArchiveIdentity(id, taskId, attemptId);
        requireArchiveBinding(binding);
        if (phase == null || !phase.matches("[A-Z_]+") || verifiedPages < 0 || totalPages < 0
            || verifiedPages > totalPages || staging == null || !staging.matches("[0-9a-f]{32}")) return false;
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            ContentValues values = new ContentValues();
            values.put("archive_phase", phase);
            values.put("archive_verified_pages", verifiedPages);
            values.put("archive_total_pages", totalPages);
            values.put("archive_staging", staging);
            return Database.getDatabase().update(TABLE_NAME, values,
                "id_gallery=? AND task_id=? AND archive_attempt_id=? AND archive_binding=? AND archive_state='REQUESTING'",
                new String[]{Integer.toString(id), taskId, attemptId, binding}) == 1;
        }
    }

    public static boolean isArchiveOutcomeUnknown(long epoch, int id, String taskId) {
        if (id <= 0 || taskId == null || !taskId.matches("[0-9a-f]{32}")) return false;
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            SQLiteDatabase db = Database.getDatabase();
            if (db == null || !db.isOpen()) return false;
            try (Cursor cursor = db.query(TABLE_NAME, new String[]{"id_gallery"},
                "id_gallery=? AND task_id=? AND archive_state='UNKNOWN'",
                new String[]{Integer.toString(id), taskId}, null, null, null)) {
                return cursor.moveToFirst();
            }
        }
    }

    public static boolean hasUnsettledArchiveAttempt(long epoch, int id, String taskId) {
        if (id <= 0 || taskId == null || !taskId.matches("[0-9a-f]{32}")) return false;
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            SQLiteDatabase db = Database.getDatabase();
            if (db == null || !db.isOpen()) return false;
            try (Cursor cursor = db.query(TABLE_NAME, new String[]{"id_gallery"},
                "id_gallery=? AND task_id=? AND archive_state IN ('REQUESTING','UNKNOWN')",
                new String[]{Integer.toString(id), taskId}, null, null, null)) {
                return cursor.moveToFirst();
            }
        }
    }

    @Nullable
    public static String archiveAttemptId(long epoch, int id, String taskId) {
        if (id <= 0 || taskId == null || !taskId.matches("[0-9a-f]{32}")) return null;
        synchronized (storageLock) {
            if (epoch != generation.get()) return null;
            SQLiteDatabase db = Database.getDatabase();
            if (db == null || !db.isOpen()) return null;
            try (Cursor cursor = db.query(TABLE_NAME, new String[]{"archive_attempt_id"},
                "id_gallery=? AND task_id=? AND archive_state='UNKNOWN'",
                new String[]{Integer.toString(id), taskId}, null, null, null)) {
                if (!cursor.moveToFirst() || cursor.isNull(0)) return null;
                String attemptId = cursor.getString(0);
                return attemptId.matches("[0-9a-f]{32}") ? attemptId : null;
            }
        }
    }

    public static boolean updateArchiveTaskStatus(long epoch, int id, String taskId,
                                                  String attemptId, String binding, String state,
                                                  String failure, String phase,
                                                  String expectedArchiveState) {
        if (id <= 0 || taskId == null || !taskId.matches("[0-9a-f]{32}")
            || attemptId == null || !attemptId.matches("[0-9a-f]{32}")
            || (binding != null && !binding.matches("[0-9a-f]{32}"))
            || !("REQUESTING".equals(expectedArchiveState) || "UNKNOWN".equals(expectedArchiveState))
            || (binding == null && !"UNKNOWN".equals(expectedArchiveState))
            || !java.util.Arrays.asList("NOT_STARTED", "DOWNLOADING", "PAUSED", "FAILED", "CANCELED").contains(state)
            || failure == null || phase == null) return false;
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            ContentValues values = new ContentValues();
            values.put("state", state);
            values.put("failure", failure);
            values.put("archive_phase", phase);
            String bindingClause = binding == null ? " AND archive_binding IS NULL" : " AND archive_binding=?";
            String[] identity = binding == null
                ? new String[]{Integer.toString(id), taskId, attemptId, expectedArchiveState}
                : new String[]{Integer.toString(id), taskId, attemptId, binding, expectedArchiveState};
            return Database.getDatabase().update(TABLE_NAME, values,
                "id_gallery=? AND task_id=? AND download_mode='ARCHIVE_ZIP'"
                    + " AND archive_attempt_id=?" + bindingClause + " AND archive_state=?", identity) == 1;
        }
    }

    public static boolean queueExplicitArchiveRetry(long epoch, int id, String taskId, String attemptId) {
        requireArchiveIdentity(id, taskId, attemptId);
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            ContentValues values = new ContentValues();
            values.put("state", "NOT_STARTED");
            values.put("failure", "NONE");
            values.put("archive_phase", "QUEUED");
            return Database.getDatabase().update(TABLE_NAME, values,
                "id_gallery=? AND task_id=? AND archive_attempt_id=? AND archive_state='UNKNOWN' AND archive_phase='REQUEST_OUTCOME_UNKNOWN'",
                new String[]{Integer.toString(id), taskId, attemptId}) == 1;
        }
    }

    public static boolean completeArchiveAttempt(long epoch, int id, String taskId, String attemptId,
                                                 String binding) {
        requireArchiveIdentity(id, taskId, attemptId);
        requireArchiveBinding(binding);
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            ContentValues values = new ContentValues();
            values.put("archive_state", "NONE");
            values.putNull("archive_attempt_id");
            values.putNull("archive_binding");
            values.put("archive_phase", "FINISHED");
            return Database.getDatabase().update(TABLE_NAME, values,
                "id_gallery=? AND task_id=? AND archive_attempt_id=? AND archive_binding=? AND archive_state='REQUESTING'",
                new String[]{Integer.toString(id), taskId, attemptId, binding}) == 1;
        }
    }

    public static void remove(long epoch, int id, String taskId) {
        execute(() -> removeNow(epoch, id, taskId));
    }

    public static boolean removeNow(long epoch, int id, String taskId) {
        return removeNow(epoch, id, taskId, false);
    }

    public static boolean removeCanceledArchive(long epoch, int id, String taskId) {
        return removeNow(epoch, id, taskId, true);
    }

    public static boolean markArchiveCancellation(long epoch, int id, String taskId) {
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            try {
                ContentValues values = new ContentValues();
                values.put("archive_cancel_requested", 1);
                return Database.getDatabase().update(TABLE_NAME, values,
                    "id_gallery=? AND task_id=? AND download_mode='ARCHIVE_ZIP'",
                    new String[]{Integer.toString(id), taskId}) == 1;
            } catch (RuntimeException exception) {
                LogUtility.e("Unable to record archive cancellation", exception);
                return false;
            }
        }
    }

    private static boolean removeNow(long epoch, int id, String taskId, boolean canceledArchive) {
        synchronized (storageLock) {
            if (epoch != generation.get()) return false;
            try {
                SQLiteDatabase db = Database.getDatabase();
                db.beginTransaction();
                try {
                    String[] identity = {Integer.toString(id), taskId};
                    if (canceledArchive) {
                        db.execSQL("INSERT OR REPLACE INTO " + CANCELED_ARCHIVES
                            + " (id_gallery,archive_attempt_id,archive_binding)"
                            + " SELECT id_gallery,archive_attempt_id,archive_binding FROM " + TABLE_NAME
                            + " WHERE id_gallery=? AND task_id=? AND download_mode='ARCHIVE_ZIP' AND archive_cancel_requested=1"
                            + " AND archive_state IN ('REQUESTING','UNKNOWN')", identity);
                    }
                    int removed = db.delete(TABLE_NAME, "id_gallery=? AND task_id=?" + (canceledArchive
                        ? " AND download_mode='ARCHIVE_ZIP' AND archive_cancel_requested=1"
                        : " AND archive_state='NONE' AND archive_attempt_id IS NULL AND archive_binding IS NULL"),
                        identity);
                    if (removed != 1) return false;
                    Queries.DownloadTable.removeGallery(id);
                    db.setTransactionSuccessful();
                    return true;
                } finally {
                    db.endTransaction();
                }
            } catch (RuntimeException exception) {
                LogUtility.e("Unable to remove download task", exception);
                return false;
            }
        }
    }

    public static List<GalleryDownloaderManager> load(Context context) {
        synchronized (storageLock) {
            return loadLocked(context);
        }
    }

    public static void loadIntoQueue(Context context) {
        loadIntoQueue(context, true);
    }

    public static void loadIntoQueue(Context context, boolean recoverInFlightArchiveAttempts) {
        synchronized (hydrationLock) {
            long currentGeneration = generation.get();
            if (loadedGeneration == currentGeneration
                && (!recoverInFlightArchiveAttempts || recoveredGeneration == currentGeneration)) return;
            List<GalleryDownloaderManager> tasks;
            synchronized (storageLock) {
                if (recoverInFlightArchiveAttempts) reconcileFinishedArchiveTasks();
                if (recoverInFlightArchiveAttempts && recoveredGeneration != currentGeneration) {
                    Database.getDatabase().execSQL("UPDATE DownloadTasks SET archive_state='UNKNOWN', archive_phase='REQUEST_OUTCOME_UNKNOWN'"
                        + " WHERE archive_state='REQUESTING' AND archive_phase NOT IN ('TRANSFERRING','VALIDATING','PUBLISHING')");
                }
                tasks = loadLocked(context);
                for (GalleryDownloaderManager task : tasks) {
                    if (!task.downloader().persistRestoredState())
                        throw new IllegalStateException("Unable to persist restored download state");
                }
            }
            loadedGeneration = currentGeneration;
            if (recoverInFlightArchiveAttempts) recoveredGeneration = currentGeneration;
            for (GalleryDownloaderManager task : tasks) {
                if (DownloadQueue.addRestored(task)) task.downloader().recoverArchiveCancellation();
            }
        }
    }

    private static void reconcileFinishedArchiveTasks() {
        SQLiteDatabase db = Database.getDatabase();
        if (db == null || !db.isOpen()) throw new IllegalStateException("Download task database is unavailable");
        List<String[]> candidates = new ArrayList<>();
        try (Cursor cursor = db.query(TABLE_NAME, new String[]{"id_gallery", "task_id", "archive_staging"},
            "download_mode='ARCHIVE_ZIP' AND archive_phase='FINISHED' AND archive_state='NONE'"
                + " AND archive_attempt_id IS NULL AND archive_binding IS NULL",
            null, null, null, null)) {
            while (cursor.moveToNext()) {
                String taskId = cursor.getString(1);
                if (taskId == null || !taskId.matches("[0-9a-f]{32}")) continue;
                String staging = cursor.isNull(2) ? null : cursor.getString(2);
                if (staging != null && !staging.matches("[0-9a-f]{32}")) continue;
                candidates.add(new String[]{Integer.toString(cursor.getInt(0)), taskId, staging});
            }
        }
        List<String[]> completedTasks = new ArrayList<>();
        for (String[] candidate : candidates) {
            if (candidate[2] != null) {
                try {
                    ArchiveTransferClient.discardStaging(Global.DOWNLOADFOLDER, candidate[2]);
                } catch (IOException exception) {
                    LogUtility.w("Unable to clean completed archive staging: "
                        + exception.getClass().getSimpleName());
                    continue;
                }
            }
            completedTasks.add(candidate);
        }
        db.beginTransaction();
        try {
            for (String[] task : completedTasks) {
                if (db.delete(TABLE_NAME, "id_gallery=? AND task_id=? AND download_mode='ARCHIVE_ZIP'"
                        + " AND archive_phase='FINISHED' AND archive_state='NONE'"
                        + " AND archive_attempt_id IS NULL AND archive_binding IS NULL",
                    new String[]{task[0], task[1]}) == 1)
                    Queries.DownloadTable.removeGallery(Integer.parseInt(task[0]));
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static List<GalleryDownloaderManager> loadLocked(Context context) {
        List<GalleryDownloaderManager> tasks = new ArrayList<>();
        Database.getDatabase().execSQL("UPDATE DownloadTasks SET task_id=lower(hex(randomblob(16))) WHERE task_id='' ");
        try (Cursor cursor = Database.getDatabase().query(TABLE_NAME, null,
                "archive_cancel_requested=1"
                    + " OR (download_mode='PAGES' AND archive_state='NONE' AND archive_attempt_id IS NULL AND archive_binding IS NULL)"
                    + " OR (download_mode='ARCHIVE_ZIP' AND (archive_state='UNKNOWN'"
                    + " OR (archive_state='REQUESTING' AND archive_phase IN ('TRANSFERRING','VALIDATING','PUBLISHING'))"
                    + " OR (archive_state='NONE' AND archive_attempt_id IS NULL AND archive_binding IS NULL"
                    + " AND archive_phase IN ('QUEUED','WAITING_QUOTA','FAILED','PAUSED'))))",
                null, null, null, "queue_order, id_gallery")) {
            while (cursor.moveToNext()) {
                try {
                    tasks.add(GalleryDownloaderManager.restore(context, cursor));
                } catch (RuntimeException exception) {
                    LogUtility.e("Unable to restore a download task", exception);
                }
            }
        }
        return tasks;
    }

    public static void migrateLegacy(SQLiteDatabase db) {
        try (Cursor tables = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='Downloads'", null)) {
            if (!tables.moveToFirst()) return;
        }
        boolean hasRangeStart = hasColumn(db, "Downloads", "range_start");
        boolean hasRangeEnd = hasColumn(db, "Downloads", "range_end");
        String rangeStart = hasRangeStart ? "range_start" : "-1";
        String rangeEnd = hasRangeEnd ? "range_end" : "-1";
        db.execSQL("INSERT OR IGNORE INTO DownloadTasks "
            + "(id_gallery,range_start,range_end,title,state,failure,queue_order) "
            + "SELECT Downloads.id_gallery," + rangeStart + "," + rangeEnd + ",COALESCE(title_pretty,''),'PAUSED','NONE',Downloads.id_gallery "
            + "FROM Downloads LEFT JOIN Gallery ON id_gallery=idGallery");
    }

    public static void addRepairColumns(SQLiteDatabase db) {
        if (!hasColumn(db, TABLE_NAME, "target_path")) db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN target_path TEXT");
        if (!hasColumn(db, TABLE_NAME, "repair_pages")) db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN repair_pages TEXT");
    }

    public static void addRetryClockColumns(SQLiteDatabase db) {
        if (!hasColumn(db, TABLE_NAME, "retry_duration")) db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN retry_duration INTEGER NOT NULL DEFAULT 0 CHECK(retry_duration >= 0)");
        if (!hasColumn(db, TABLE_NAME, "retry_elapsed_start")) db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN retry_elapsed_start INTEGER NOT NULL DEFAULT 0 CHECK(retry_elapsed_start >= 0)");
        if (!hasColumn(db, TABLE_NAME, "retry_elapsed_deadline")) db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN retry_elapsed_deadline INTEGER NOT NULL DEFAULT 0 CHECK(retry_elapsed_deadline >= 0)");
        if (!hasColumn(db, TABLE_NAME, "retry_boot")) db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN retry_boot INTEGER NOT NULL DEFAULT -1 CHECK(retry_boot >= -1)");
        if (!hasColumn(db, TABLE_NAME, "retry_installation")) db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN retry_installation TEXT");
    }

    public static void addAttemptColumn(SQLiteDatabase db) {
        if (!hasColumn(db, TABLE_NAME, "attempt_in_flight"))
            db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN attempt_in_flight INTEGER NOT NULL DEFAULT 0 CHECK(attempt_in_flight BETWEEN 0 AND 2)");
    }

    public static void addTaskIdentityColumn(SQLiteDatabase db) {
        if (!hasColumn(db, TABLE_NAME, "task_id"))
            db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN task_id TEXT NOT NULL DEFAULT '' CHECK(length(task_id) IN (0, 32))");
        db.execSQL("UPDATE DownloadTasks SET task_id=lower(hex(randomblob(16))) WHERE task_id='' ");
    }

    public static void addArchiveAttemptColumns(SQLiteDatabase db) {
        if (!hasColumn(db, TABLE_NAME, "archive_state"))
            db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN archive_state TEXT NOT NULL DEFAULT 'NONE' CHECK(archive_state IN ('NONE','REQUESTING','UNKNOWN'))");
        if (!hasColumn(db, TABLE_NAME, "archive_attempt_id"))
            db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN archive_attempt_id TEXT CHECK(archive_attempt_id IS NULL OR length(archive_attempt_id)=32)");
    }

    public static void addArchiveBindingColumn(SQLiteDatabase db) {
        if (!hasColumn(db, TABLE_NAME, "archive_binding"))
            db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN archive_binding TEXT CHECK(archive_binding IS NULL OR length(archive_binding)=32)");
    }

    public static void addArchiveDownloadColumns(SQLiteDatabase db) {
        if (!hasColumn(db, TABLE_NAME, "download_mode"))
            db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN download_mode TEXT NOT NULL DEFAULT 'PAGES' CHECK(download_mode IN ('PAGES','ARCHIVE_ZIP'))");
        if (!hasColumn(db, TABLE_NAME, "archive_phase"))
            db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN archive_phase TEXT NOT NULL DEFAULT 'NONE' CHECK(archive_phase IN ('NONE','QUEUED','WAITING_QUOTA','REQUESTING_ARCHIVE','TRANSFERRING','VALIDATING','PUBLISHING','FINISHED','PAUSED','FAILED','CANCELED','REQUEST_OUTCOME_UNKNOWN'))");
        if (!hasColumn(db, TABLE_NAME, "archive_staging"))
            db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN archive_staging TEXT CHECK(archive_staging IS NULL OR length(archive_staging)=32)");
        if (!hasColumn(db, TABLE_NAME, "archive_verified_pages"))
            db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN archive_verified_pages INTEGER NOT NULL DEFAULT 0 CHECK(archive_verified_pages >= 0)");
        if (!hasColumn(db, TABLE_NAME, "archive_total_pages"))
            db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN archive_total_pages INTEGER NOT NULL DEFAULT 0 CHECK(archive_total_pages >= 0)");
    }

    public static void addArchiveRateLimitRetryColumn(SQLiteDatabase db) {
        if (!hasColumn(db, TABLE_NAME, "archive_429_retries"))
            db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN archive_429_retries INTEGER NOT NULL DEFAULT 0 CHECK(archive_429_retries BETWEEN 0 AND 1)");
    }

    private static boolean hasColumn(SQLiteDatabase db, String table, String column) {
        try (Cursor cursor = db.rawQuery("PRAGMA table_info(`" + table + "`)", null)) {
            int name = cursor.getColumnIndexOrThrow("name");
            while (cursor.moveToNext()) if (column.equals(cursor.getString(name))) return true;
        }
        return false;
    }

    static void addArchiveCancellation(SQLiteDatabase db) {
        if (!hasColumn(db, TABLE_NAME, "archive_cancel_requested"))
            db.execSQL("ALTER TABLE DownloadTasks ADD COLUMN archive_cancel_requested INTEGER NOT NULL DEFAULT 0"
                + " CHECK(archive_cancel_requested IN (0,1))");
        db.execSQL(CREATE_CANCELED_ARCHIVES);
    }

    public static void restore(Context context, ReadingProgress.RestoreAction action) throws IOException {
        synchronized (hydrationLock) {
            synchronized (storageLock) {
                action.run();
                generation.incrementAndGet();
            }
            DownloadQueue.replaceAfterRestore(context);
        }
    }
}
