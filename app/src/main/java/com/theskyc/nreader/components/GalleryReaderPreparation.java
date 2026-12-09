package com.theskyc.nreader.components;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.theskyc.nreader.api.GalleryDetailRequests;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.files.GalleryFolder;
import com.theskyc.nreader.files.PageFile;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Prepares one reader launch without owning a view or changing reading progress. */
public final class GalleryReaderPreparation {
    public enum Failure { PROGRESS, SOURCE, MISSING_LOCAL_PAGE, SUPERSEDED }

    public interface Callback {
        void onReady(GenericGallery gallery, GalleryFolder folder, ReadingPosition position);
        void onFailure(Failure failure);
    }

    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private final GenericGallery original;
    private final Callback callback;
    private final AtomicBoolean active = new AtomicBoolean(true);
    private final AtomicBoolean recorded = new AtomicBoolean();
    private final long historyGeneration;
    private volatile GalleryDetailRequests.Subscription subscription;
    private ReadingProgress.Snapshot progress;

    public GalleryReaderPreparation(Context context, GenericGallery gallery, Callback callback) {
        this.context = context.getApplicationContext();
        this.original = gallery;
        this.callback = callback;
        historyGeneration = Queries.HistoryTable.generation();
    }

    public void start(boolean fromBeginning, boolean online) {
        ReadingProgress.loadSnapshot(original.getId(), snapshot -> {
            if (!active.get()) return;
            progress = snapshot;
            if (!snapshot.isCurrent()) {
                fail(Failure.SUPERSEDED);
            } else if (!snapshot.available && !fromBeginning) {
                fail(Failure.PROGRESS);
            } else {
                ReadingPosition position = fromBeginning || snapshot.position == null
                    ? new ReadingPosition(1, 0f) : snapshot.position;
                worker.execute(() -> prepareSource(position, online));
            }
        });
    }

    public void cancel() {
        active.set(false);
        GalleryDetailRequests.Subscription request = subscription;
        if (request != null) request.cancelRequest();
    }

    public void recordOpened(GenericGallery resolved) {
        if (original instanceof LocalGallery || !recorded.compareAndSet(false, true)) return;
        SimpleGallery history = resolved instanceof Gallery ? ((Gallery) resolved).toSimpleGallery()
            : original instanceof SimpleGallery ? (SimpleGallery) original
            : original instanceof Gallery ? ((Gallery) original).toSimpleGallery() : null;
        if (history == null) return;
        worker.execute(() -> {
            try {
                synchronized (Queries.HistoryTable.class) {
                    if (Queries.HistoryTable.generation() == historyGeneration) Queries.HistoryTable.addGallery(history);
                }
            } catch (RuntimeException error) {
                LogUtility.w("Unable to record opened gallery", error);
            }
        });
    }

    private void prepareSource(ReadingPosition position, boolean online) {
        if (!active.get()) return;
        try {
            File directory = original instanceof LocalGallery ? ((LocalGallery) original).getDirectory()
                : original.getId() > 0 ? Global.findGalleryFolder(context, original.getId()) : null;
            if (!online && directory != null) {
                LocalGallery local = new LocalGallery(directory);
                if (original.getId() > 0 && local.getId() != original.getId()) {
                    fail(Failure.SUPERSEDED);
                    return;
                }
                GalleryFolder folder = local.getGalleryFolder();
                PageFile page = folder == null ? null : folder.getPage(position.page);
                long length = page == null ? 0 : page.length();
                long modified = page == null ? 0 : page.lastModified();
                if (!local.isValid() || position.page > local.getPageCount()
                    || !com.theskyc.nreader.files.DownloadIntegrity.isReadablePage(page)) {
                    fail(Failure.MISSING_LOCAL_PAGE);
                    return;
                }
                local.calculateSizes(active::get);
                ready(local, folder, position, () -> page.isFile() && page.length() == length
                    && page.lastModified() == modified);
                return;
            }
            if (original instanceof Gallery && complete(original)) {
                ready(original, null, position.clamp(original.getPageCount()), () -> true);
                return;
            }
            if (original.getId() <= 0) {
                fail(Failure.SOURCE);
                return;
            }
            GalleryDetailRequests.Subscription request = GalleryDetailRequests.open(context, original.getId(),
                new GalleryDetailRequests.Callback() {
                    @Override public void onSuccess(List<GenericGallery> galleries) {
                        accept(galleries, position, () -> true);
                    }
                    @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt, BooleanSupplier valid) {
                        if (valid.getAsBoolean()) accept(galleries, position, valid);
                    }
                    @Override public void onRelated(List<SimpleGallery> related) { }
                    @Override public void onFailure(Exception error) { fail(Failure.SOURCE); }
                    @Override public void onEnd() { fail(Failure.SOURCE); }
                });
            subscription = request;
            if (!active.get()) request.cancelRequest();
        } catch (RuntimeException error) {
            LogUtility.w("Unable to prepare gallery reader", error);
            fail(Failure.SOURCE);
        }
    }

    private static boolean complete(GenericGallery gallery) {
        return gallery instanceof Gallery && gallery.isValid() && gallery.getPageCount() > 0
            && !gallery.getGalleryData().isIncomplete();
    }

    private void accept(List<GenericGallery> galleries, ReadingPosition position, BooleanSupplier valid) {
        if (galleries.size() != 1 || galleries.get(0).getId() != original.getId() || !complete(galleries.get(0))) {
            fail(Failure.SOURCE);
            return;
        }
        GenericGallery gallery = galleries.get(0);
        ready(gallery, null, position.clamp(gallery.getPageCount()), valid);
    }

    private void ready(GenericGallery gallery, GalleryFolder folder, ReadingPosition position, BooleanSupplier valid) {
        main.post(() -> {
            if (!active.get()) return;
            if (!progress.isCurrent()) {
                fail(Failure.SUPERSEDED);
                return;
            }
            if (!valid.getAsBoolean()) {
                if (folder != null) fail(Failure.MISSING_LOCAL_PAGE);
                return;
            }
            if (active.compareAndSet(true, false)) {
                cancel();
                callback.onReady(gallery, folder, position);
            }
        });
    }

    private void fail(Failure failure) {
        main.post(() -> {
            if (active.compareAndSet(true, false)) {
                cancel();
                callback.onFailure(failure);
            }
        });
    }
}
