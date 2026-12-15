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
import com.theskyc.nreader.settings.SourceSelectionStore;
import com.theskyc.nreader.components.BundledSources;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SourceDownloadScheduler {
    static final String TASK_ID = "source_download_task_id";
    static final String REVISION = "source_download_revision";
    private static final ExecutorService SOURCE_STATE_CHANGES = Executors.newSingleThreadExecutor();

    private SourceDownloadScheduler() {}

    @WorkerThread
    public static synchronized SourceDownloadTask enqueue(Context context, UnitKey key, String title, @Nullable String coverUrl) {
        if (!isSourceEnabled(context, key.workKey().sourceId()))
            throw new IllegalStateException("Source is disabled");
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
                if (task.state() != SourceDownloadTask.State.QUEUED) continue;
                if (isSourceEnabled(context, task.unitKey())) schedule(context, task);
                else SourceDownloadTaskStore.pauseForDisabledSource(database, task.taskId(), null,
                    System.currentTimeMillis());
            }
        } catch (RuntimeException failure) {
            LogUtility.w("Unable to schedule pending source downloads", failure);
        }
    }

    public static void sourceEnablementChanged(Context context,
            com.theskyc.nreader.api.source.SourceId sourceId, boolean enabled) {
        Context appContext = context.getApplicationContext();
        SOURCE_STATE_CHANGES.execute(() -> {
            boolean currentlyEnabled = isSourceEnabled(appContext, sourceId);
            SQLiteDatabase database = Database.getDatabase();
            if (database == null) return;
            long now = System.currentTimeMillis();
            for (SourceDownloadTask task : SourceDownloadTaskStore.listForSource(database, sourceId)) {
                if (currentlyEnabled) {
                    if (SourceDownloadTaskStore.resumeForEnabledSource(database, task.taskId(), now)) {
                        SourceDownloadTask queued = SourceDownloadTaskStore.findById(database, task.taskId());
                        if (queued != null) schedule(appContext, queued);
                    }
            } else if (SourceDownloadTaskStore.pauseForDisabledSource(database, task.taskId(), task.claimId(), now)) {
                    WorkManager.getInstance(appContext).cancelAllWorkByTag(workTag(task));
                }
            }
        });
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
        if (!isSourceEnabled(context, key.workKey().sourceId())) return false;
        SQLiteDatabase db = Database.getDatabase();
        SourceDownloadTask task = db == null ? null : SourceDownloadTaskStore.find(db, key);
        if (task == null || !SourceDownloadTaskStore.requeue(db, task.taskId(), System.currentTimeMillis())) return false;
        SourceDownloadTask queued = SourceDownloadTaskStore.findById(db, task.taskId());
        if (queued != null && queued.state() == SourceDownloadTask.State.QUEUED) schedule(context, queued);
        return true;
    }

    static boolean isSourceEnabled(Context context, UnitKey key) {
        return isSourceEnabled(context, key.workKey().sourceId());
    }

    private static boolean isSourceEnabled(Context context, com.theskyc.nreader.api.source.SourceId sourceId) {
        com.theskyc.nreader.api.source.SourceDescriptor descriptor = BundledSources.registry().find(sourceId);
        return descriptor != null && SourceSelectionStore.isEnabled(context, BundledSources.registry(), descriptor);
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
