// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Source-neutral persistence for unit downloads. */
public final class SourceDownloadTaskStore {
    public static final int MAX_PENDING_TASKS = 32;
    public static final class QueueFullException extends IllegalStateException {
        public QueueFullException() { super("Source download queue is full"); }
    }
    public static final String TABLE_NAME = "SourceDownloadTasks";
    public static final String CREATE_TABLE = "CREATE TABLE IF NOT EXISTS " + TABLE_NAME + " ("
        + "task_id TEXT NOT NULL PRIMARY KEY CHECK(length(task_id)=32),"
        + "source_id TEXT NOT NULL CHECK(length(source_id) BETWEEN 1 AND 32),"
        + "native_work_id TEXT NOT NULL CHECK(length(native_work_id) BETWEEN 1 AND 256),"
        + "unit_kind TEXT NOT NULL CHECK(unit_kind IN ('DEFAULT','NATIVE')),"
        + "native_unit_id TEXT NOT NULL DEFAULT '' CHECK(length(native_unit_id) <= 256),"
        + "title TEXT NOT NULL CHECK(length(title) BETWEEN 1 AND 512),"
        + "cover_url TEXT CHECK(cover_url IS NULL OR length(cover_url) <= 4096),"
        + "state TEXT NOT NULL CHECK(state IN ('QUEUED','DOWNLOADING','PAUSED','FAILED','COMPLETE')),"
        + "completed_pages INTEGER NOT NULL DEFAULT 0 CHECK(completed_pages >= 0),"
        + "total_pages INTEGER NOT NULL DEFAULT 0 CHECK(total_pages >= 0 AND completed_pages <= total_pages),"
        + "failure_code TEXT CHECK(failure_code IS NULL OR length(failure_code) <= 64),"
        + "revision INTEGER NOT NULL DEFAULT 0 CHECK(revision >= 0),"
        + "claim_id TEXT CHECK(claim_id IS NULL OR length(claim_id)=32),"
        + "created_at INTEGER NOT NULL CHECK(created_at >= 0),"
        + "updated_at INTEGER NOT NULL CHECK(updated_at >= created_at),"
        + "CHECK((unit_kind='DEFAULT' AND native_unit_id='') OR (unit_kind='NATIVE' AND native_unit_id<>'')),"
        + "CHECK((state='DOWNLOADING') = (claim_id IS NOT NULL)),"
        + "UNIQUE(source_id,native_work_id,unit_kind,native_unit_id));";

    private SourceDownloadTaskStore() { }

    public static void createTable(@NonNull SQLiteDatabase db) {
        db.execSQL(CREATE_TABLE);
    }

    @NonNull
    public static SourceDownloadTask create(@NonNull SQLiteDatabase db, @NonNull UnitKey unitKey,
                                            @NonNull String title, @Nullable String coverUrl,
                                            long now) {
        db.beginTransaction();
        try {
            SourceDownloadTask existing = find(db, unitKey);
            if (existing != null) {
                if (requeue(db, existing.taskId(), now)) {
                    existing = findById(db, existing.taskId());
                }
                db.setTransactionSuccessful();
                return existing;
            }
            try (Cursor count = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_NAME + " WHERE state<>'COMPLETE'", null)) {
                if (!count.moveToFirst() || count.getInt(0) >= MAX_PENDING_TASKS)
                    throw new QueueFullException();
            }
            String taskId = UUID.randomUUID().toString().replace("-", "");
            SourceDownloadTask task = new SourceDownloadTask(taskId, unitKey, title, coverUrl,
                SourceDownloadTask.State.QUEUED, 0, 0, null, now, now, 0, null);
            db.insertOrThrow(TABLE_NAME, null, values(task));
            db.setTransactionSuccessful();
            return task;
        } finally {
            db.endTransaction();
        }
    }

    @Nullable
    public static SourceDownloadTask find(@NonNull SQLiteDatabase db, @NonNull UnitKey unitKey) {
        String[] identity = identity(unitKey);
        try (Cursor cursor = db.query(TABLE_NAME, null,
            "source_id=? AND native_work_id=? AND unit_kind=? AND native_unit_id=?",
            identity, null, null, null)) {
            return cursor.moveToFirst() ? read(cursor) : null;
        }
    }

    @NonNull
    public static List<SourceDownloadTask> list(@NonNull SQLiteDatabase db) {
        return listMatching(db, null, null);
    }

    @NonNull
    public static List<SourceDownloadTask> listForSource(@NonNull SQLiteDatabase db,
                                                           @NonNull SourceId sourceId) {
        return listMatching(db, "source_id=?", new String[]{sourceId.value()});
    }

    @Nullable
    public static SourceDownloadTask findById(@NonNull SQLiteDatabase db, @NonNull String taskId) {
        try (Cursor cursor = db.query(TABLE_NAME, null, "task_id=?", new String[]{taskId}, null, null, null)) {
            return cursor.moveToFirst() ? read(cursor) : null;
        }
    }

    @NonNull
    public static List<SourceDownloadTask> listForWork(@NonNull SQLiteDatabase db, @NonNull WorkKey key) {
        return listMatching(db, "source_id=? AND native_work_id=?",
            new String[]{key.sourceId().value(), key.nativeId()});
    }

    @NonNull
    private static List<SourceDownloadTask> listMatching(SQLiteDatabase db, String selection, String[] arguments) {
        List<SourceDownloadTask> tasks = new ArrayList<>();
        try (Cursor cursor = db.query(TABLE_NAME, null, selection, arguments, null, null, "created_at, task_id")) {
            while (cursor.moveToNext()) tasks.add(read(cursor));
        }
        return tasks;
    }

    public static boolean updateProgress(@NonNull SQLiteDatabase db, @NonNull String taskId,
                                         @NonNull String claimId, int expectedRevision,
                                         @NonNull SourceDownloadTask.State state, int completedPages,
                                         int totalPages, @Nullable String failureCode, long updatedAt) {
        if (!claimId.matches("[0-9a-f]{32}") || expectedRevision < 1 || completedPages < 0
            || totalPages < completedPages || updatedAt < 0
            || (state == SourceDownloadTask.State.COMPLETE && (totalPages == 0 || completedPages != totalPages))
            || (state != SourceDownloadTask.State.DOWNLOADING && state != SourceDownloadTask.State.PAUSED
                && state != SourceDownloadTask.State.FAILED && state != SourceDownloadTask.State.COMPLETE)) return false;
        ContentValues values = new ContentValues();
        values.put("state", state.name());
        values.put("completed_pages", completedPages);
        values.put("total_pages", totalPages);
        if (failureCode == null) values.putNull("failure_code");
        else values.put("failure_code", failureCode);
        boolean active = state == SourceDownloadTask.State.DOWNLOADING;
        values.put("revision", expectedRevision + (active ? 0 : 1));
        if (active) values.put("claim_id", claimId);
        else values.putNull("claim_id");
        String progressGuard = state == SourceDownloadTask.State.DOWNLOADING || state == SourceDownloadTask.State.COMPLETE
            ? " AND completed_pages<=? AND (total_pages=0 OR total_pages=?)" : "";
        String[] identity = progressGuard.isEmpty()
            ? new String[]{taskId, claimId, Integer.toString(expectedRevision)}
            : new String[]{taskId, claimId, Integer.toString(expectedRevision),
                Integer.toString(completedPages), Integer.toString(totalPages)};
        SourceDownloadTask current = findById(db, taskId);
        if (current == null) return false;
        values.put("updated_at", Math.max(current.updatedAt(), updatedAt));
        return db.update(TABLE_NAME, values,
            "task_id=? AND state='DOWNLOADING' AND claim_id=? AND revision=?" + progressGuard,
            identity) == 1;
    }

    @Nullable
    public static SourceDownloadTask claim(@NonNull SQLiteDatabase db, @NonNull String taskId,
                                           @NonNull String claimId, long now) {
        return claim(db, taskId, claimId, null, now);
    }

    @Nullable
    public static SourceDownloadTask claim(@NonNull SQLiteDatabase db, @NonNull String taskId,
                                           @NonNull String claimId, @Nullable Integer queuedRevision, long now) {
        if (!claimId.matches("[0-9a-f]{32}") || now < 0) return null;
        db.beginTransaction();
        try (SQLiteStatement update = db.compileStatement("UPDATE " + TABLE_NAME
            + " SET state='DOWNLOADING', claim_id=?, revision=revision+1, updated_at=MAX(updated_at,?),"
            + " completed_pages=0, total_pages=0 WHERE task_id=?"
            + " AND ((state='QUEUED' AND (? IS NULL OR revision=?))"
            + " OR (state='DOWNLOADING' AND claim_id=?))")) {
            update.bindString(1, claimId);
            update.bindLong(2, now);
            update.bindString(3, taskId);
            if (queuedRevision == null) {
                update.bindNull(4);
                update.bindNull(5);
            } else {
                update.bindLong(4, queuedRevision);
                update.bindLong(5, queuedRevision);
            }
            update.bindString(6, claimId);
            if (update.executeUpdateDelete() != 1) return null;
            try (Cursor cursor = db.query(TABLE_NAME, null, "task_id=?", new String[]{taskId}, null, null, null)) {
                if (!cursor.moveToFirst()) return null;
                SourceDownloadTask task = read(cursor);
                db.setTransactionSuccessful();
                return task;
            }
        } finally {
            db.endTransaction();
        }
    }

    public static int requeueInterrupted(@NonNull SQLiteDatabase db, long now) {
        try (SQLiteStatement update = db.compileStatement("UPDATE " + TABLE_NAME + " SET state='QUEUED', claim_id=NULL, "
            + "revision=revision+1, completed_pages=0, total_pages=0, updated_at=MAX(updated_at,?) "
            + "WHERE state='DOWNLOADING'")) {
            update.bindLong(1, now);
            return update.executeUpdateDelete();
        }
    }

    public static boolean pause(@NonNull SQLiteDatabase db, String taskId, long now) {
        return transition(db, taskId, "'QUEUED','DOWNLOADING'", SourceDownloadTask.State.PAUSED, now);
    }

    public static boolean pauseForDisabledSource(@NonNull SQLiteDatabase db,
            @NonNull String taskId, @Nullable String claimId, long now) {
        try (SQLiteStatement update = db.compileStatement("UPDATE " + TABLE_NAME
            + " SET state='PAUSED', claim_id=NULL, revision=revision+1,"
            + " failure_code='SOURCE_DISABLED', updated_at=MAX(updated_at,?)"
            + " WHERE task_id=? AND state IN ('QUEUED','DOWNLOADING')"
            + " AND ((state='QUEUED' AND ? IS NULL) OR (state='DOWNLOADING' AND claim_id=?))")) {
            update.bindLong(1, now);
            update.bindString(2, taskId);
            if (claimId == null) {
                update.bindNull(3);
                update.bindNull(4);
            } else {
                update.bindString(3, claimId);
                update.bindString(4, claimId);
            }
            return update.executeUpdateDelete() == 1;
        }
    }

    public static boolean resumeForEnabledSource(@NonNull SQLiteDatabase db, @NonNull String taskId, long now) {
        try (SQLiteStatement update = db.compileStatement("UPDATE " + TABLE_NAME
            + " SET state='QUEUED', claim_id=NULL, revision=revision+1,"
            + " failure_code=NULL, updated_at=MAX(updated_at,?)"
            + " WHERE task_id=? AND state='PAUSED' AND failure_code='SOURCE_DISABLED'")) {
            update.bindLong(1, now);
            update.bindString(2, taskId);
            return update.executeUpdateDelete() == 1;
        }
    }

    public static boolean requeue(@NonNull SQLiteDatabase db, String taskId, long now) {
        return transition(db, taskId, "'PAUSED','FAILED'", SourceDownloadTask.State.QUEUED, now);
    }

    private static boolean transition(SQLiteDatabase db, String taskId, String previousStates,
                                      SourceDownloadTask.State target, long now) {
        try (SQLiteStatement update = db.compileStatement("UPDATE " + TABLE_NAME
            + " SET state=?, claim_id=NULL, revision=revision+1, completed_pages=0, total_pages=0,"
            + " failure_code=NULL, updated_at=MAX(updated_at,?) WHERE task_id=? AND state IN (" + previousStates + ")")) {
            update.bindString(1, target.name());
            update.bindLong(2, now);
            update.bindString(3, taskId);
            return update.executeUpdateDelete() == 1;
        }
    }

    public static boolean remove(@NonNull SQLiteDatabase db, @NonNull UnitKey unitKey) {
        return db.delete(TABLE_NAME,
            "source_id=? AND native_work_id=? AND unit_kind=? AND native_unit_id=?", identity(unitKey)) == 1;
    }

    public static boolean invalidateCompleted(@NonNull SQLiteDatabase db, SourceDownloadTask task, long now) {
        try (SQLiteStatement update = db.compileStatement("UPDATE " + TABLE_NAME
            + " SET state='FAILED', revision=revision+1, completed_pages=0, total_pages=0,"
            + " failure_code='LOCAL_COPY_UNAVAILABLE', updated_at=MAX(updated_at,?)"
            + " WHERE task_id=? AND state='COMPLETE' AND revision=?")) {
            update.bindLong(1, now);
            update.bindString(2, task.taskId());
            update.bindLong(3, task.revision());
            return update.executeUpdateDelete() == 1;
        }
    }

    @NonNull
    private static ContentValues values(SourceDownloadTask task) {
        ContentValues values = new ContentValues();
        UnitKey unit = task.unitKey();
        WorkKey work = unit.workKey();
        values.put("task_id", task.taskId());
        values.put("source_id", work.sourceId().value());
        values.put("native_work_id", work.nativeId());
        values.put("unit_kind", unit.isDefaultUnit() ? "DEFAULT" : "NATIVE");
        values.put("native_unit_id", unit.isDefaultUnit() ? "" : unit.nativeId());
        values.put("title", task.title());
        if (task.coverUrl() == null) values.putNull("cover_url");
        else values.put("cover_url", task.coverUrl());
        values.put("state", task.state().name());
        values.put("completed_pages", task.completedPages());
        values.put("total_pages", task.totalPages());
        if (task.failureCode() == null) values.putNull("failure_code");
        else values.put("failure_code", task.failureCode());
        values.put("created_at", task.createdAt());
        values.put("updated_at", task.updatedAt());
        values.put("revision", task.revision());
        if (task.claimId() == null) values.putNull("claim_id");
        else values.put("claim_id", task.claimId());
        return values;
    }

    @NonNull
    private static SourceDownloadTask read(Cursor cursor) {
        SourceId sourceId = SourceId.of(cursor.getString(cursor.getColumnIndexOrThrow("source_id")));
        WorkKey workKey = new WorkKey(sourceId, cursor.getString(cursor.getColumnIndexOrThrow("native_work_id")));
        String unitKind = cursor.getString(cursor.getColumnIndexOrThrow("unit_kind"));
        String nativeUnitId = cursor.getString(cursor.getColumnIndexOrThrow("native_unit_id"));
        UnitKey unitKey = "DEFAULT".equals(unitKind) ? UnitKey.defaultUnit(workKey)
            : UnitKey.nativeUnit(workKey, nativeUnitId);
        int failureColumn = cursor.getColumnIndexOrThrow("failure_code");
        return new SourceDownloadTask(
            cursor.getString(cursor.getColumnIndexOrThrow("task_id")), unitKey,
            cursor.getString(cursor.getColumnIndexOrThrow("title")),
            cursor.isNull(cursor.getColumnIndexOrThrow("cover_url")) ? null
                : cursor.getString(cursor.getColumnIndexOrThrow("cover_url")),
            SourceDownloadTask.State.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("state"))),
            cursor.getInt(cursor.getColumnIndexOrThrow("completed_pages")),
            cursor.getInt(cursor.getColumnIndexOrThrow("total_pages")),
            cursor.isNull(failureColumn) ? null : cursor.getString(failureColumn),
            cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
            cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")),
            cursor.getInt(cursor.getColumnIndexOrThrow("revision")),
            cursor.isNull(cursor.getColumnIndexOrThrow("claim_id")) ? null
                : cursor.getString(cursor.getColumnIndexOrThrow("claim_id")));
    }

    private static String[] identity(UnitKey unitKey) {
        WorkKey work = unitKey.workKey();
        return new String[]{work.sourceId().value(), work.nativeId(),
            unitKey.isDefaultUnit() ? "DEFAULT" : "NATIVE", unitKey.isDefaultUnit() ? "" : unitKey.nativeId()};
    }
}
