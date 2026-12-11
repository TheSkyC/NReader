package com.theskyc.nreader.async.downloader;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.async.database.SourceDownloadTask;
import com.theskyc.nreader.async.database.SourceDownloadTaskStore;
import com.theskyc.nreader.files.DownloadIntegrity;
import com.theskyc.nreader.files.SourceDownloadFiles;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Downloads and verifies a single complete reading unit. */
public final class SourceDownloadWorker extends Worker {
    private static final long MAX_PAGE_BYTES = 50L * 1024 * 1024;
    private static final long MAX_UNIT_BYTES = 1024L * 1024 * 1024;
    private final CancellationSignal cancellationSignal = new CancellationSignal();

    public SourceDownloadWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    @NonNull
    @Override
    public Result doWork() {
        String taskId = getInputData().getString(SourceDownloadScheduler.TASK_ID);
        int revision = getInputData().getInt(SourceDownloadScheduler.REVISION, -1);
        if (taskId == null || !taskId.matches("[0-9a-f]{32}") || revision < 0) return Result.failure();
        SQLiteDatabase db = Database.getDatabase();
        if (db == null) return Result.retry();
        String claimId = getId().toString().replace("-", "");
        SourceDownloadTask task = SourceDownloadTaskStore.claim(db, taskId, claimId, revision,
            System.currentTimeMillis());
        if (task == null) return Result.success();
        SourceDownloadFiles files = new SourceDownloadFiles(getApplicationContext(), task);
        Path staging = null;
        try {
            SourcePageManifest existingManifest = null;
            try {
                existingManifest = files.readManifest();
            } catch (IOException invalidLocalCopy) {
                LogUtility.w("Rebuilding an invalid source download");
            }
            if (existingManifest != null) {
                int existingPages = existingManifest.pages().size();
                update(db, task, SourceDownloadTask.State.COMPLETE, existingPages, existingPages, null);
                return Result.success();
            }
            SourceDownloadPlan plan = SourceDownloadPlan.resolve(getApplicationContext(), task.unitKey(), cancellationSignal);
            int total = plan.manifest().pages().size();
            if (total < 1 || total > SourceDownloadFiles.MAX_PAGES)
                throw new IOException("Reading unit page count is outside the supported range");
            if (!update(db, task, SourceDownloadTask.State.DOWNLOADING, 0, total, null))
                return Result.success();
            staging = files.prepareStaging();
            long downloadedBytes = 0;
            for (int ordinal = 1; ordinal <= total; ordinal++) {
                cancellationSignal.throwIfCanceled();
                long limit = Math.min(MAX_PAGE_BYTES, MAX_UNIT_BYTES - downloadedBytes);
                if (limit <= 0) throw new IOException("Reading unit exceeds the download size limit");
                File page = SourceDownloadFiles.pagePath(staging, ordinal).toFile();
                plan.download(ordinal, page.toPath(), limit, cancellationSignal);
                if (!DownloadIntegrity.isVerifiedPage(page)) throw new IOException("Page verification failed");
                downloadedBytes += Files.size(page.toPath());
                if (downloadedBytes > MAX_UNIT_BYTES) throw new IOException("Reading unit exceeds the download size limit");
                if (!update(db, task, SourceDownloadTask.State.DOWNLOADING, ordinal, total, null))
                    return Result.success();
            }
            db.beginTransaction();
            try {
                cancellationSignal.throwIfCanceled();
                if (update(db, task, SourceDownloadTask.State.COMPLETE, total, total, null)) {
                    files.publish(staging, plan.manifest());
                    staging = null;
                    db.setTransactionSuccessful();
                }
            } finally {
                db.endTransaction();
            }
            return Result.success();
        } catch (IOException | RuntimeException failure) {
            if (failure instanceof OperationCanceledException || isStopped()) {
                // WorkManager will rerun the same request. Explicit pauses invalidate this claim.
                return Result.retry();
            }
            LogUtility.w("Unable to download source reading unit");
            update(db, task, SourceDownloadTask.State.FAILED, 0, 0, "DOWNLOAD_FAILED");
            return Result.failure();
        } finally {
            if (staging != null) {
                try {
                    SourceDownloadFiles.discardStaging(staging);
                } catch (IOException cleanupFailure) {
                    LogUtility.w("Unable to clean source download staging files");
                }
            }
        }
    }

    @Override
    public void onStopped() {
        cancellationSignal.cancel();
        super.onStopped();
    }

    private boolean update(SQLiteDatabase db, SourceDownloadTask task, SourceDownloadTask.State state,
                           int completed, int total, String failureCode) {
        return SourceDownloadTaskStore.updateProgress(db, task.taskId(), task.claimId(),
            task.revision(), state, completed, total, failureCode, System.currentTimeMillis());
    }
}
