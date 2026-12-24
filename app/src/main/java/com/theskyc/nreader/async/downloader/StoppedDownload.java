// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.content.Context;
import android.net.Uri;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.async.database.GalleryStateRepository;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.Executor;

/** Detached state for deciding whether a stopped download is restored or cleaned up. */
public final class StoppedDownload {
    private enum Decision { PENDING, RESTORE, CLEANUP }

    private final Context application;
    private final Gallery gallery;
    private final String title;
    private final Uri thumbnail;
    private final int start;
    private final int end;
    private final File repairFolder;
    private final List<Integer> repairPages;
    private final int id;
    private final long generation;
    private final DeferredDownloadCleanup.Lease lease;
    private final Executor cleanupExecutor;
    private final GalleryDownloaderV2 stoppedTask;
    private final GalleryDownloaderV2.Status previousStatus;
    private final GalleryDownloaderV2.RetryState initialRetryState;
    private WeakReference<GeneralActivity> feedbackHost = new WeakReference<>(null);
    private Decision decision = Decision.PENDING;
    private boolean ready;
    private boolean processed;
    private File folder;

    StoppedDownload(Context application, GalleryDownloaderV2 downloader, long generation,
                    DeferredDownloadCleanup.Lease lease, Executor cleanupExecutor,
                    GalleryDownloaderV2.Status previousStatus, GalleryDownloaderV2.RetryState initialRetryState) {
        this.application = application;
        this.gallery = downloader.getGallery();
        this.title = downloader.getPathTitle();
        this.thumbnail = downloader.getThumbnail();
        this.start = downloader.getStart();
        this.end = downloader.getEnd();
        this.repairFolder = downloader.getRepairFolder();
        this.repairPages = downloader.getRepairPages();
        this.id = downloader.getId();
        this.generation = generation;
        this.lease = lease;
        this.cleanupExecutor = cleanupExecutor;
        this.stoppedTask = downloader;
        this.previousStatus = previousStatus;
        this.initialRetryState = initialRetryState;
    }

    public synchronized void undo(GeneralActivity activity) {
        if (decision != Decision.PENDING) return;
        decision = Decision.RESTORE;
        feedbackHost = new WeakReference<>(activity);
        DeferredDownloadCleanup.discard(id, lease);
        processIfReady();
    }

    public boolean canUndo() {
        return gallery != null || stoppedTask.getDownloadMode() != GalleryDownloaderV2.DownloadMode.ARCHIVE_ZIP;
    }

    public synchronized void dismiss() {
        if (decision != Decision.PENDING) return;
        decision = Decision.CLEANUP;
        processIfReady();
    }

    synchronized void ready(File folder) {
        this.folder = folder;
        ready = true;
        processIfReady();
    }

    private void processIfReady() {
        if (!ready || processed || decision == Decision.PENDING) return;
        processed = true;
        if (generation != DownloadTaskStore.generation()) return;
        if (decision == Decision.RESTORE) {
            cleanupExecutor.execute(this::restore);
        } else if (lease != null) {
            File target = folder;
            cleanupExecutor.execute(() -> DeferredDownloadCleanup.finish(id, lease, () -> {
                if (generation != DownloadTaskStore.generation()) return;
                File resolved = target == null ? Global.findGalleryFolder(application, id) : target;
                Global.recursiveDelete(resolved);
                GalleryStateRepository.invalidateLocalFiles();
            }));
        }
    }

    private void restore() {
        if (generation != DownloadTaskStore.generation()) return;
        if (!canUndo()) return;
        try {
            GalleryDownloaderManager replacement = gallery == null
                ? new GalleryDownloaderManager(application, title, thumbnail, id)
                : new GalleryDownloaderManager(application, gallery, start, end,
                    stoppedTask.getDownloadMode() == GalleryDownloaderV2.DownloadMode.ARCHIVE_ZIP);
            if (repairFolder != null && repairPages != null)
                replacement.downloader().configureRepair(repairFolder, repairPages);
            GalleryDownloaderV2.RetryState retryState = stoppedTask.stoppedRetryState(previousStatus);
            replacement.downloader().restoreRetryState(retryState == null ? initialRetryState : retryState);
            GeneralActivity host = feedbackHost.get();
            Context context = host == null || host.isFinishing() || host.isDestroyed() ? application : host;
            DownloadGalleryV2.enqueue(context, replacement, generation);
        } catch (RuntimeException exception) {
            LogUtility.e("Unable to restore stopped download", exception);
            GeneralActivity host = feedbackHost.get();
            if (host != null && !host.isFinishing() && !host.isDestroyed()) {
                FeedbackCenter.show(host, new FeedbackMessage(host.getString(R.string.download_error_storage),
                    FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.IMPORTANT,
                    "download-restore-" + id, 5000, false, null, null));
            }
        }
    }
}
