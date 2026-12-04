// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.theskyc.nreader.utility.LogUtility;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class DownloadRetryWorker extends Worker {
    public DownloadRetryWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    @NonNull
    @Override
    public Result doWork() {
        try {
            WorkManager.getInstance(getApplicationContext()).enqueue(
                new OneTimeWorkRequest.Builder(DownloadGalleryV2.class).addTag("download-queue-retry").build())
                .getResult().get(15, TimeUnit.SECONDS);
            return Result.success();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return Result.retry();
        } catch (ExecutionException | TimeoutException | RuntimeException exception) {
            LogUtility.e("Unable to resume download queue", exception);
            return Result.retry();
        }
    }
}
