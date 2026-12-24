// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.OneTimeWorkRequest;
import androidx.work.ExistingWorkPolicy;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.WorkRequest;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.theskyc.nreader.LocalActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.async.database.GalleryStateRepository;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;

import org.json.JSONException;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class DownloadGalleryV2 extends Worker {
    private static final ReentrantLock lock = new ReentrantLock();
    private static final Object enqueueHandoff = new Object();
    private static final Object recoveryScheduleLock = new Object();
    private static final String RECOVERY_WORK_NAME = "download-queue-recovery";
    private volatile GalleryDownloaderV2 currentDownload;

    @Override
    public void onStopped() {
        GalleryDownloaderV2 downloader = currentDownload;
        if (downloader != null) downloader.requeueIfRunning();
    }

    public DownloadGalleryV2(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    public static void downloadGallery(Context context, GenericGallery gallery) {
        if (gallery.getId() > 0) enqueue(context, fullGalleryPages(context, gallery));
    }

    private static GalleryDownloaderManager fullGalleryPages(Context context, GenericGallery gallery) {
        if (gallery instanceof Gallery && gallery.isValid() && !gallery.getGalleryData().isIncomplete())
            return new GalleryDownloaderManager(context, (Gallery) gallery, 0, gallery.getPageCount() - 1);
        if (gallery instanceof SimpleGallery)
            return new GalleryDownloaderManager(context, gallery.getTitle(),
                ((SimpleGallery) gallery).getThumbnail(), gallery.getId());
        return new GalleryDownloaderManager(context, null, null, gallery.getId());
    }

    private static void downloadGallery(Context context, String title, Uri thumbnail, int id) {
        if (id < 1) return;
        enqueue(context, new GalleryDownloaderManager(context, title, thumbnail, id));
    }

    private static void downloadGallery(Context context, Gallery gallery, int start, int end) {
        enqueue(context, new GalleryDownloaderManager(context, gallery, start, end));
    }

    static void enqueue(Context context, GalleryDownloaderManager manager) {
        enqueue(context, manager, -1);
    }

    public static void downloadArchive(Context context, Gallery gallery) {
        if (gallery == null || !gallery.isValid() || gallery.getGalleryData().isIncomplete()
            || gallery.getPageCount() <= 0 || gallery.getPageCount() != gallery.getGalleryData().getPages().size()) {
            showQueueFeedback(new WeakReference<>(findFeedbackHost(context)), R.string.download_error_invalid_data);
            return;
        }
        enqueue(context, new GalleryDownloaderManager(context, gallery, 0, gallery.getPageCount() - 1, true),
            -1, R.string.download_added_to_queue);
    }

    public static void downloadFullGallery(Context context, GenericGallery gallery, boolean preferZip) {
        if (gallery.getId() <= 0) return;
        if (preferZip && ArchiveRequestClient.canRequestArchive(context)) {
            downloadArchive(context, gallery instanceof Gallery ? (Gallery) gallery : null);
            return;
        }
        enqueue(context, fullGalleryPages(context, gallery), -1,
            preferZip ? R.string.download_zip_fallback_queued : R.string.download_added_to_queue);
    }

    static void enqueue(Context context, GalleryDownloaderManager manager, long expectedGeneration) {
        enqueue(context, manager, expectedGeneration, 0);
    }

    private static void enqueue(Context context, GalleryDownloaderManager manager, long expectedGeneration,
                                int queuedMessage) {
        Context application = context.getApplicationContext();
        WeakReference<GeneralActivity> feedbackHost = new WeakReference<>(findFeedbackHost(context));
        DownloadTaskStore.execute(() -> {
            int error = 0;
            boolean queued = false;
            try {
                synchronized (enqueueHandoff) {
                    if (!manager.downloader().isRepairTargetCurrent()) throw new IOException("Repair target changed");
                    if (scheduleRecovery(application) == null)
                        throw new IllegalStateException("Unable to protect queued download");
                    queued = DownloadQueue.add(manager, expectedGeneration, queuedMessage == 0);
                    if (queued) {
                        GalleryStateRepository.invalidate();
                        startWork(application);
                    } else if (expectedGeneration < 0 || expectedGeneration == DownloadTaskStore.generation()) {
                        error = com.theskyc.nreader.R.string.download_conflicting_task;
                    }
                }
            } catch (IOException | RuntimeException exception) {
                LogUtility.e("Unable to enqueue download", exception);
                error = exception instanceof DownloadTaskStore.QueueFullException
                    ? com.theskyc.nreader.R.string.download_queue_full
                    : com.theskyc.nreader.R.string.download_error_storage;
            }
            if (error != 0) showQueueFeedback(feedbackHost, error);
            else if (queued && queuedMessage != 0) showQueueFeedback(feedbackHost, queuedMessage);
        });
    }

    @Nullable
    private static GeneralActivity findFeedbackHost(Context context) {
        while (context instanceof ContextWrapper && !(context instanceof GeneralActivity)) {
            context = ((ContextWrapper) context).getBaseContext();
        }
        return context instanceof GeneralActivity ? (GeneralActivity) context : null;
    }

    public static void loadDownloads(Context context) {
        loadDownloads(context, true);
    }

    public static void loadDownloads(Context context, boolean recoverInFlightArchiveAttempts) {
        Context application = context.getApplicationContext();
        DownloadTaskStore.execute(() -> {
            try {
                DownloadTaskStore.loadIntoQueue(application, recoverInFlightArchiveAttempts);
                startWork(application);
            } catch (RuntimeException exception) {
                LogUtility.e("Unable to restore download queue", exception);
                try {
                    // Let the worker retry after a transient database or hydration failure.
                    startWork(application);
                } catch (RuntimeException schedulingException) {
                    LogUtility.e("Unable to schedule download queue recovery", schedulingException);
                }
            }
        });
    }

    public static void downloadRange(Context context, Gallery gallery, int start, int end) {
        enqueue(context, new GalleryDownloaderManager(context, gallery, start, end), -1, R.string.download_added_to_queue);
    }

    public static void repair(Context context, Gallery gallery, File folder, List<Integer> pages) {
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, gallery, 0, gallery.getPageCount() - 1);
        manager.downloader().configureRepair(folder, pages);
        enqueue(context, manager);
    }

    public static void repair(Context context, Gallery gallery, com.theskyc.nreader.files.DownloadRepairTarget target,
                              List<Integer> pages, long expectedGeneration) {
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, gallery, 0, gallery.getPageCount() - 1);
        manager.downloader().configureRepair(target.folder, pages);
        manager.downloader().setRepairTarget(target);
        enqueue(context, manager, expectedGeneration, R.string.download_added_to_queue);
    }

    public static void restart(Context context, GalleryDownloaderV2 downloader) {
        Gallery gallery = downloader.getGallery();
        if (downloader.isRepairTask()) {
            GalleryDownloaderManager manager = gallery == null
                ? new GalleryDownloaderManager(context, downloader.getPathTitle(), downloader.getThumbnail(), downloader.getId())
                : new GalleryDownloaderManager(context, gallery, downloader.getStart(), downloader.getEnd());
            manager.downloader().configureRepair(downloader.getRepairFolder(), downloader.getRepairPages());
            enqueue(context, manager);
            return;
        }
        if (gallery != null) {
            downloadGallery(context, gallery, downloader.getStart(), downloader.getEnd());
        } else if (downloader.getId() > 0) {
            downloadGallery(context, downloader.getPathTitle(), downloader.getThumbnail(), downloader.getId());
        }
    }

    public static void restartAfterCancel(Context context, GalleryDownloaderV2 downloader) {
        downloader.cancel(false, () -> restart(context, downloader));
    }

    public static void switchRejectedArchiveToPages(Context context, GalleryDownloaderV2 archive) {
        Context application = context.getApplicationContext();
        WeakReference<GeneralActivity> host = new WeakReference<>(findFeedbackHost(context));
        DownloadTaskStore.execute(() -> {
            int message;
            boolean queued = false;
            try {
                Gallery gallery = archive.getGallery();
                GalleryDownloaderManager pages = gallery == null
                    ? new GalleryDownloaderManager(application, archive.getTitle(), archive.getThumbnail(), archive.getId())
                    : new GalleryDownloaderManager(application, gallery, 0, gallery.getPageCount() - 1);
                synchronized (enqueueHandoff) {
                    if (scheduleRecovery(application) == null)
                        throw new IllegalStateException("Unable to protect the replacement download");
                    queued = DownloadQueue.replaceRejectedArchive(archive, pages);
                    if (queued) startWork(application);
                }
                message = queued ? R.string.download_added_to_queue : R.string.download_conflicting_task;
            } catch (RuntimeException exception) {
                LogUtility.e("Unable to switch archive download to pages", exception);
                message = R.string.download_error_storage;
            }
            if (queued) archive.onArchiveReplaced();
            showQueueFeedback(host, message);
        });
    }

    private static void showQueueFeedback(WeakReference<GeneralActivity> host, int message) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            GeneralActivity activity = host.get();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
            boolean queued = message == R.string.download_added_to_queue || message == R.string.download_zip_fallback_queued;
            FeedbackCenter.show(activity, new FeedbackMessage(activity.getString(message),
                queued ? FeedbackMessage.Category.SUCCESS : FeedbackMessage.Category.ERROR,
                queued ? FeedbackMessage.Priority.ROUTINE : FeedbackMessage.Priority.IMPORTANT,
                queued ? "download-queued" : "download-enqueue-" + message, queued ? 3500 : 5000, false,
                queued ? activity.getString(R.string.download_view_action) : null,
                queued ? current -> current.startActivity(new Intent(current, LocalActivity.class)) : null));
        });
    }

    public static void startWork(@Nullable Context context) {
        if (context != null) {
            WorkRequest DownloadGalleryWorkRequest = new OneTimeWorkRequest.Builder(DownloadGalleryV2.class).build();
            WorkManager.getInstance(context).enqueue(DownloadGalleryWorkRequest);
        }
    }

    @NonNull
    @Override
    public Result doWork() {
        UUID recoveryId = null;
        boolean reconciled = false;
        try {
            lock.lockInterruptibly();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return Result.retry();
        }
        try {
            try {
                synchronized (enqueueHandoff) {
                    DownloadTaskStore.loadIntoQueue(getApplicationContext());
                }
            } catch (RuntimeException exception) {
                LogUtility.e("Unable to restore download queue for worker", exception);
                return Result.retry();
            }
            recoveryId = scheduleRecovery(getApplicationContext());
            if (recoveryId == null) return Result.retry();
            Set<GalleryDownloaderV2> scheduled = new HashSet<>();
            GalleryDownloaderManager entry = DownloadQueue.fetch();
            while (entry != null && !isStopped()) {
                LogUtility.d("Downloading: " + entry.downloader().getId());
                currentDownload = entry.downloader();
                if (isStopped()) break;
                scheduled.remove(currentDownload);
                currentDownload.runDownload(this::isStopped,
                    () -> DownloadQueue.hasOtherFetchable(currentDownload));
                GalleryDownloaderV2 completed = currentDownload;
                currentDownload = null;
                if (!isStopped() && completed.wasYieldedForFairness()
                    && !DownloadQueue.rotate(completed)) return Result.retry();
                if (!isStopped() && !completed.wasYieldedForFairness()
                    && completed.getStatus() == GalleryDownloaderV2.Status.NOT_STARTED) {
                    if (!scheduleRetry(completed)) return Result.retry();
                    scheduled.add(completed);
                }
                entry = DownloadQueue.fetch();
            }
            if (!isStopped() && !scheduleWaitingTasks(scheduled)) return Result.retry();
            reconciled = !isStopped();
        } finally {
            currentDownload = null;
            lock.unlock();
            if (reconciled && recoveryId != null) {
                try {
                    WorkManager.getInstance(getApplicationContext()).cancelWorkById(recoveryId);
                } catch (RuntimeException exception) {
                    LogUtility.w("Unable to cancel download queue recovery", exception);
                }
            }
        }
        return Result.success();
    }

    @Nullable
    private static UUID scheduleRecovery(Context context) {
        synchronized (recoveryScheduleLock) {
            try {
                WorkManager manager = WorkManager.getInstance(context);
                List<WorkInfo> existing = manager.getWorkInfosForUniqueWork(RECOVERY_WORK_NAME)
                    .get(15, TimeUnit.SECONDS);
                for (WorkInfo info : existing) {
                    if (info.getState() == WorkInfo.State.ENQUEUED) return info.getId();
                }
                for (WorkInfo info : existing) {
                    if (info.getState() == WorkInfo.State.BLOCKED) return info.getId();
                }
                ExistingWorkPolicy policy = existing.stream()
                    .anyMatch(info -> info.getState() == WorkInfo.State.RUNNING)
                    ? ExistingWorkPolicy.APPEND_OR_REPLACE : ExistingWorkPolicy.KEEP;
                OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(DownloadRetryWorker.class)
                    .addTag("download-queue-recovery")
                    .setInitialDelay(15, TimeUnit.MINUTES).build();
                manager.enqueueUniqueWork(RECOVERY_WORK_NAME, policy, request)
                    .getResult().get(15, TimeUnit.SECONDS);
                return request.getId();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException | TimeoutException | RuntimeException exception) {
                LogUtility.e("Unable to schedule download queue recovery", exception);
            }
            return null;
        }
    }

    private boolean scheduleWaitingTasks(Set<GalleryDownloaderV2> scheduled) {
        for (GalleryDownloaderV2 downloader : DownloadQueue.getDownloaders()) {
            if (downloader.getStatus() != GalleryDownloaderV2.Status.NOT_STARTED) continue;
            if (downloader.isWaitingForRetry() && scheduled.contains(downloader)) continue;
            if (!scheduleRetry(downloader)) return false;
        }
        return true;
    }

    private boolean scheduleRetry(GalleryDownloaderV2 downloader) {
        if (!downloader.persistRetryWait()) return false;
        long delay = downloader.retryWaitMillis();
        if (delay > DownloadRetryPolicy.MAX_AUTOMATIC_WAIT_MILLIS)
            return downloader.requireManualRetry();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(DownloadRetryWorker.class)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS).build();
        try {
            WorkManager.getInstance(getApplicationContext()).enqueueUniqueWork(
                "download-retry-" + downloader.getId(), ExistingWorkPolicy.REPLACE, request)
                .getResult().get(15, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException | RuntimeException exception) {
            LogUtility.e("Unable to schedule download retry", exception);
            return false;
        }
        return true;
    }



}
