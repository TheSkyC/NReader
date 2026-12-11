package com.theskyc.nreader.async.downloader;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.async.database.SourceDownloadTask;
import com.theskyc.nreader.async.database.SourceDownloadTaskStore;
import com.theskyc.nreader.files.SourceDownloadFiles;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

public final class SourceDownloadScheduler {
    static final String TASK_ID = "source_download_task_id";
    static final String REVISION = "source_download_revision";

    private SourceDownloadScheduler() {}

    @WorkerThread
    public static synchronized SourceDownloadTask enqueue(Context context, UnitKey key, String title, @Nullable String coverUrl) {
        if (!SourceDownloadPlan.supports(key))
            throw new IllegalArgumentException("Source does not support unit downloads");
        SQLiteDatabase database = Database.getDatabase();
        if (database == null) throw new IllegalStateException("Source download database is unavailable");
        SourceDownloadTask task = SourceDownloadTaskStore.create(database, key, title, coverUrl, System.currentTimeMillis());
        if (task.state() == SourceDownloadTask.State.QUEUED) schedule(context, task);
        return task;
    }

    public static void recover(Context context) {
        SQLiteDatabase database = Database.getDatabase();
        if (database == null) return;
        try {
            Set<String> retainedTaskIds = new HashSet<>();
            for (SourceDownloadTask task : SourceDownloadTaskStore.list(database)) {
                if (task.state() != SourceDownloadTask.State.COMPLETE) retainedTaskIds.add(task.taskId());
            }
            SourceDownloadTaskStore.requeueInterrupted(database, System.currentTimeMillis());
            try {
                SourceDownloadFiles.recoverInterruptedFiles(context, retainedTaskIds);
            } catch (IOException failure) {
                LogUtility.w("Unable to recover interrupted source downloads");
            }
            for (SourceDownloadTask task : SourceDownloadTaskStore.list(database)) {
                if (task.state() == SourceDownloadTask.State.QUEUED) schedule(context, task);
            }
        } catch (RuntimeException failure) {
            LogUtility.w("Unable to schedule pending source downloads", failure);
        }
    }

    @WorkerThread
    public static synchronized boolean pause(Context context, UnitKey key) {
        SQLiteDatabase db = Database.getDatabase();
        SourceDownloadTask task = db == null ? null : SourceDownloadTaskStore.find(db, key);
        if (task == null || !SourceDownloadTaskStore.pause(db, task.taskId(), System.currentTimeMillis())) return false;
        WorkManager.getInstance(context).cancelAllWorkByTag(workTag(task));
        return true;
    }

    @WorkerThread
    public static synchronized boolean retry(Context context, UnitKey key) {
        SQLiteDatabase db = Database.getDatabase();
        SourceDownloadTask task = db == null ? null : SourceDownloadTaskStore.find(db, key);
        if (task == null || !SourceDownloadTaskStore.requeue(db, task.taskId(), System.currentTimeMillis())) return false;
        SourceDownloadTask queued = SourceDownloadTaskStore.findById(db, task.taskId());
        if (queued != null && queued.state() == SourceDownloadTask.State.QUEUED) schedule(context, queued);
        return true;
    }

    @WorkerThread
    public static synchronized boolean remove(Context context, UnitKey key) {
        SQLiteDatabase db = Database.getDatabase();
        if (db == null) return false;
        SourceDownloadTask task;
        db.beginTransaction();
        try {
            task = SourceDownloadTaskStore.find(db, key);
            if (task == null) return false;
            new SourceDownloadFiles(context, task).deletePublished();
            if (!SourceDownloadTaskStore.remove(db, key)) return false;
            db.setTransactionSuccessful();
        } catch (IOException failure) {
            LogUtility.w("Unable to remove the downloaded reading unit");
            return false;
        } finally {
            db.endTransaction();
        }
        WorkManager.getInstance(context).cancelAllWorkByTag(workTag(task));
        return true;
    }

    private static void schedule(Context context, SourceDownloadTask task) {
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SourceDownloadWorker.class)
            .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(new Data.Builder().putString(TASK_ID, task.taskId())
                .putInt(REVISION, task.revision()).build())
            .addTag(workTag(task))
            .build();
        WorkManager.getInstance(context).enqueueUniqueWork(workTag(task) + "-" + task.revision(),
            ExistingWorkPolicy.KEEP, request);
    }

    private static String workTag(SourceDownloadTask task) {
        return "source-download-" + task.taskId();
    }
}
