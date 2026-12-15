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
import java.nio.file.LinkOption;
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
        if (!SourceDownloadScheduler.isSourceEnabled(getApplicationContext(), task.unitKey())) {
            SourceDownloadTaskStore.pauseForDisabledSource(db, task.taskId(), task.claimId(), System.currentTimeMillis());
            return Result.success();
        }
        SourceDownloadFiles files = new SourceDownloadFiles(getApplicationContext(), task);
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
            Path staging = files.prepareStaging(claimId, plan.manifest(), plan.fingerprint());
            int currentPrefix = files.verifiedPagePrefix(staging, plan.manifest(), plan.fingerprint());
            SourceDownloadFiles.Checkpoint checkpoint = files.findReusableCheckpoint(
                staging, plan.manifest(), plan.fingerprint());
            if (!update(db, task, SourceDownloadTask.State.DOWNLOADING, 0, total, null))
                return Result.success();
            long downloadedBytes = 0;
            for (int ordinal = 1; ordinal <= total; ordinal++) {
                if (!SourceDownloadScheduler.isSourceEnabled(getApplicationContext(), task.unitKey())) {
                    SourceDownloadTaskStore.pauseForDisabledSource(db, task.taskId(), task.claimId(), System.currentTimeMillis());
                    return Result.success();
                }
                cancellationSignal.throwIfCanceled();
                long limit = Math.min(MAX_PAGE_BYTES, MAX_UNIT_BYTES - downloadedBytes);
                if (limit <= 0) throw new IOException("Reading unit exceeds the download size limit");
                File page = SourceDownloadFiles.pagePath(staging, ordinal).toFile();
                Path incoming = SourceDownloadFiles.incomingPagePath(staging, ordinal);
                Files.deleteIfExists(incoming);
                if (ordinal > currentPrefix) {
                    if (page.exists()) Files.delete(page.toPath());
                    if (checkpoint != null && ordinal <= checkpoint.completedPages) {
                        Path checkpointPage = SourceDownloadFiles.pagePath(checkpoint.directory, ordinal);
                        if (!Files.isRegularFile(checkpointPage, LinkOption.NOFOLLOW_LINKS)
                            || !DownloadIntegrity.isVerifiedPage(checkpointPage.toFile()))
                            throw new IOException("Checkpoint page verification failed");
                        Files.copy(checkpointPage, incoming, LinkOption.NOFOLLOW_LINKS);
                    } else {
                        plan.download(ordinal, incoming, limit, cancellationSignal);
                    }
                    if (!DownloadIntegrity.isVerifiedPage(incoming.toFile()))
                        throw new IOException("Page verification failed");
                    long incomingBytes = Files.size(incoming);
                    if (incomingBytes > MAX_PAGE_BYTES || incomingBytes > limit)
                        throw new IOException("Reading unit page exceeds the download size limit");
                    SourceDownloadFiles.publishVerifiedPage(staging, ordinal);
                }
                if (!DownloadIntegrity.isVerifiedPage(page)) throw new IOException("Page verification failed");
                long pageBytes = Files.size(page.toPath());
                if (pageBytes > MAX_PAGE_BYTES || pageBytes > limit)
                    throw new IOException("Reading unit page exceeds the download size limit");
                downloadedBytes += pageBytes;
                if (downloadedBytes > MAX_UNIT_BYTES) throw new IOException("Reading unit exceeds the download size limit");
                if (!update(db, task, SourceDownloadTask.State.DOWNLOADING, ordinal, total, null))
                    return Result.success();
            }
            db.beginTransaction();
            try {
                cancellationSignal.throwIfCanceled();
                if (!SourceDownloadScheduler.isSourceEnabled(getApplicationContext(), task.unitKey())) {
                    SourceDownloadTaskStore.pauseForDisabledSource(db, task.taskId(), task.claimId(),
                        System.currentTimeMillis());
                    return Result.success();
                }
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
