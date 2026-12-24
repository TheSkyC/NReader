// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;

import androidx.annotation.NonNull;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Stores device-wide reader prefetch totals without content or account identifiers. */
public final class ReaderPrefetchStatsStore implements AutoCloseable {
    private static final String DATABASE_NAME = "reader-prefetch-stats.db";
    private static final String TABLE = "ReaderPrefetchStats";
    private static final int DATABASE_VERSION = 2;
    private static final Object DATABASE_LOCK = new Object();
    private static final ExecutorService IO_WORKER = Executors.newSingleThreadExecutor();

    private final SQLiteDatabase database;
    private final boolean ownsDatabase;

    public ReaderPrefetchStatsStore(@NonNull SQLiteDatabase database) {
        this(database, false);
    }

    private ReaderPrefetchStatsStore(@NonNull SQLiteDatabase database, boolean ownsDatabase) {
        this.database = database;
        this.ownsDatabase = ownsDatabase;
    }

    @NonNull
    public static ReaderPrefetchStatsStore open(@NonNull Context context) {
        Context application = context.getApplicationContext();
        File file = new File(application.getCacheDir(), DATABASE_NAME);
        SQLiteDatabase database = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null,
            SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.CREATE_IF_NECESSARY);
        boolean initialized = false;
        try {
            initializeDatabase(database);
            initialized = true;
            return new ReaderPrefetchStatsStore(database, true);
        } finally {
            if (!initialized) database.close();
        }
    }

    public static void createTable(@NonNull SQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `" + TABLE + "` ("
            + "`id` INTEGER PRIMARY KEY CHECK (`id`=1),"
            + "`response_body_bytes` INTEGER NOT NULL DEFAULT 0,"
            + "`cancelled_requests` INTEGER NOT NULL DEFAULT 0,"
            + "`visible_wait_samples` INTEGER NOT NULL DEFAULT 0,"
            + "`visible_wait_millis` INTEGER NOT NULL DEFAULT 0"
            + ")");
        database.execSQL("INSERT OR IGNORE INTO `" + TABLE + "` (`id`) VALUES (1)");
    }

    public static void executeIo(@NonNull Runnable operation) {
        IO_WORKER.execute(operation);
    }

    private static void initializeDatabase(SQLiteDatabase database) {
        synchronized (DATABASE_LOCK) {
            int version = database.getVersion();
            if (version == DATABASE_VERSION) return;
            if (version != 0 && version != 1)
                throw new SQLiteException("Unsupported reader prefetch statistics database version: " + version);
            database.beginTransaction();
            try {
                if (version == 0) createTable(database);
                else {
                    database.execSQL("ALTER TABLE `" + TABLE + "` ADD COLUMN `visible_wait_samples` INTEGER NOT NULL DEFAULT 0");
                    database.execSQL("ALTER TABLE `" + TABLE + "` ADD COLUMN `visible_wait_millis` INTEGER NOT NULL DEFAULT 0");
                }
                database.setVersion(DATABASE_VERSION);
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
        }
    }

    public void recordVisibleWait(long elapsedMillis) {
        recordVisibleWaitTotals(1, elapsedMillis);
    }

    public void recordVisibleWaitTotals(long sampleCount, long elapsedMillis) {
        if (sampleCount < 0 || elapsedMillis < 0 || (sampleCount == 0 && elapsedMillis != 0))
            throw new IllegalArgumentException("Invalid visible wait totals");
        if (sampleCount == 0) return;
        database.beginTransaction();
        try (Cursor cursor = database.rawQuery("SELECT visible_wait_samples, visible_wait_millis FROM `"
            + TABLE + "` WHERE id=1", null)) {
            long samples = 0;
            long millis = 0;
            if (cursor.moveToFirst()) {
                samples = cursor.getLong(0);
                millis = cursor.getLong(1);
            }
            ContentValues values = new ContentValues();
            values.put("visible_wait_samples", saturatedAdd(samples, sampleCount));
            values.put("visible_wait_millis", saturatedAdd(millis, elapsedMillis));
            database.update(TABLE, values, "id=1", null);
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    public void recordSession(long responseBodyBytes, long cancelledRequests) {
        if (responseBodyBytes < 0 || cancelledRequests < 0)
            throw new IllegalArgumentException("Reader prefetch metrics cannot be negative");
        if (responseBodyBytes == 0 && cancelledRequests == 0) return;

        database.beginTransaction();
        try (Cursor cursor = database.rawQuery("SELECT response_body_bytes, cancelled_requests FROM `"
            + TABLE + "` WHERE id=1", null)) {
            long totalBytes = 0;
            long totalCancelled = 0;
            if (cursor.moveToFirst()) {
                totalBytes = cursor.getLong(0);
                totalCancelled = cursor.getLong(1);
            }
            ContentValues values = new ContentValues();
            values.put("response_body_bytes", saturatedAdd(totalBytes, responseBodyBytes));
            values.put("cancelled_requests", saturatedAdd(totalCancelled, cancelledRequests));
            database.update(TABLE, values, "id=1", null);
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    @NonNull
    public Stats stats() {
        try (Cursor cursor = database.rawQuery("SELECT response_body_bytes, cancelled_requests, visible_wait_samples, visible_wait_millis FROM `"
            + TABLE + "` WHERE id=1", null)) {
            if (!cursor.moveToFirst()) return Stats.EMPTY;
            return new Stats(cursor.getLong(0), cursor.getLong(1), cursor.getLong(2), cursor.getLong(3));
        }
    }

    @Override
    public void close() {
        if (ownsDatabase && database.isOpen()) database.close();
    }

    private static long saturatedAdd(long total, long increment) {
        return total > Long.MAX_VALUE - increment ? Long.MAX_VALUE : total + increment;
    }

    public static final class Stats {
        static final Stats EMPTY = new Stats(0, 0, 0, 0);

        public final long responseBodyBytes;
        public final long cancelledRequests;
        public final long visibleWaitSamples;
        public final long visibleWaitMillis;

        Stats(long responseBodyBytes, long cancelledRequests, long visibleWaitSamples, long visibleWaitMillis) {
            this.responseBodyBytes = responseBodyBytes;
            this.cancelledRequests = cancelledRequests;
            this.visibleWaitSamples = visibleWaitSamples;
            this.visibleWaitMillis = visibleWaitMillis;
        }

        public boolean isEmpty() {
            return responseBodyBytes == 0 && cancelledRequests == 0;
        }
    }
}
