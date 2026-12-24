// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.content.Context;
import androidx.annotation.Nullable;
import com.theskyc.nreader.async.database.DownloadTaskStore;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class DownloadQueue {
    private static final List<GalleryDownloaderManager> downloadQueue = new CopyOnWriteArrayList<>();

    public static boolean add(GalleryDownloaderManager x) {
        return add(x, -1);
    }

    static boolean add(GalleryDownloaderManager x, long expectedGeneration) {
        return add(x, expectedGeneration, true);
    }

    static boolean add(GalleryDownloaderManager x, long expectedGeneration, boolean reuseExisting) {
        DownloadTaskStore.loadIntoQueue(x.downloader().getApplicationContext(), false);
        int id = x.downloader().getId();
        while (true) {
            synchronized (DownloadQueue.class) {
                if (expectedGeneration >= 0 && expectedGeneration != DownloadTaskStore.generation()) return false;
                for (GalleryDownloaderManager manager : downloadQueue)
                    if (id == manager.downloader().getId()
                        && manager.downloader().getStatus() == GalleryDownloaderV2.Status.CANCELED) return false;
            }
            DeferredDownloadCleanup.beforeNewTask(id);
            synchronized (DownloadQueue.class) {
                if (expectedGeneration >= 0 && expectedGeneration != DownloadTaskStore.generation()) return false;
                if (!DeferredDownloadCleanup.hasPending(id)) return addLocked(x, reuseExisting);
            }
        }
    }

    private static boolean addLocked(GalleryDownloaderManager x, boolean reuseExisting) {
        for (GalleryDownloaderManager manager : downloadQueue)
            if (x.downloader().getId() == manager.downloader().getId()) {
                if (manager.downloader().getStatus() == GalleryDownloaderV2.Status.CANCELED) return false;
                if (!reuseExisting || !manager.downloader().coversRequest(x.downloader())) return false;
                manager.downloader().retry();
                givePriority(manager.downloader());
                return true;
            }
        x.downloader().enablePersistence();
        if (!x.downloader().createNow()) throw new IllegalStateException("Unable to persist queued download");
        downloadQueue.add(x);
        return true;
    }

    public static boolean addRestored(GalleryDownloaderManager task) {
        int id = task.downloader().getId();
        while (true) {
            DeferredDownloadCleanup.beforeNewTask(id);
            synchronized (DownloadQueue.class) {
                if (DeferredDownloadCleanup.hasPending(id)) continue;
                for (GalleryDownloaderManager current : downloadQueue)
                    if (current.downloader().getId() == id) return false;
                downloadQueue.add(task);
                return true;
            }
        }
    }

    public static synchronized void replaceAfterRestore(Context context) {
        for (GalleryDownloaderManager task : downloadQueue) task.downloader().abandon();
        downloadQueue.clear();
        if (context != null) DownloadGalleryV2.loadDownloads(context, false);
    }

    public static GalleryDownloaderV2 fetchForData() {
        for (GalleryDownloaderManager x : downloadQueue)
            if (!x.downloader().hasData() && x.downloader().canBeFetched()) return x.downloader();
        return null;
    }

    public static GalleryDownloaderManager fetch() {
        for (GalleryDownloaderManager x : downloadQueue)
            if (x.downloader().canBeFetched()) return x;
        return null;
    }

    static boolean hasOtherFetchable(GalleryDownloaderV2 current) {
        synchronized (DownloadQueue.class) {
            for (GalleryDownloaderManager manager : downloadQueue) {
                GalleryDownloaderV2 candidate = manager.downloader();
                if (candidate != current && candidate.canBeFetched()) return true;
            }
            return false;
        }
    }

    static synchronized boolean rotate(GalleryDownloaderV2 downloader) {
        GalleryDownloaderManager manager = findManagerFromDownloader(downloader);
        if (manager == null) return false;
        if (!hasOtherFetchable(downloader)) return true;
        if (!downloader.moveToQueueTail()) return false;
        downloadQueue.remove(manager);
        downloadQueue.add(manager);
        return true;
    }

    public static CopyOnWriteArrayList<GalleryDownloaderV2> getDownloaders() {
        CopyOnWriteArrayList<GalleryDownloaderV2> downloaders = new CopyOnWriteArrayList<>();
        for (GalleryDownloaderManager manager : downloadQueue)
            if (manager.downloader().getStatus() != GalleryDownloaderV2.Status.CANCELED)
                downloaders.add(manager.downloader());
        return downloaders;
    }

    public static void addObserver(DownloadObserver observer) {
        for (GalleryDownloaderManager manager : downloadQueue)
            manager.downloader().addObserver(observer);
    }

    public static void removeObserver(DownloadObserver observer) {
        for (GalleryDownloaderManager manager : downloadQueue)
            manager.downloader().removeObserver(observer);
    }

    private static GalleryDownloaderManager findManagerFromDownloader(GalleryDownloaderV2 downloader) {
        for (GalleryDownloaderManager manager : downloadQueue)
            if (manager.downloader() == downloader)
                return manager;
        return null;
    }

    public static synchronized boolean runIfCurrent(GalleryDownloaderV2 downloader, java.util.function.BooleanSupplier command) {
        if (findManagerFromDownloader(downloader) == null
            || downloader.getStatus() == GalleryDownloaderV2.Status.CANCELED
            || downloader.getStatus() == GalleryDownloaderV2.Status.FINISHED) return false;
        return command.getAsBoolean();
    }

    static synchronized boolean replaceRejectedArchive(GalleryDownloaderV2 archive, GalleryDownloaderManager pages) {
        GalleryDownloaderManager existing = findManagerFromDownloader(archive);
        if (existing == null || !archive.replaceRejectedArchiveWith(pages.downloader())) return false;
        downloadQueue.set(downloadQueue.indexOf(existing), pages);
        return true;
    }

    public static void remove(GalleryDownloaderV2 downloader, boolean cancel) {
        remove(downloader, cancel, true);
    }

    public static synchronized void remove(GalleryDownloaderV2 downloader, boolean cancel, boolean deleteFiles) {
        remove(downloader, cancel, deleteFiles, null);
    }

    @Nullable
    public static synchronized StoppedDownload stopForUndo(GalleryDownloaderV2 downloader) {
        if (findManagerFromDownloader(downloader) == null) return null;
        return downloader.stopForUndo();
    }

    public static synchronized void remove(GalleryDownloaderV2 downloader, boolean cancel, boolean deleteFiles,
                                           Runnable afterCleanup) {
        GalleryDownloaderManager manager = findManagerFromDownloader(downloader);
        if (manager == null) return;
        if (cancel) {
            downloader.cancel(deleteFiles, afterCleanup);
            return;
        }
        downloadQueue.remove(manager);
    }

    public static synchronized void givePriority(GalleryDownloaderV2 downloader) {
        GalleryDownloaderManager manager = findManagerFromDownloader(downloader);
        if (manager == null) return;
        downloadQueue.remove(manager);
        downloadQueue.add(0, manager);
        downloader.prioritize();
    }

}
