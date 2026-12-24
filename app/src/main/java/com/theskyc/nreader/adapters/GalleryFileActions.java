package com.theskyc.nreader.adapters;

import android.os.Handler;
import android.os.Looper;
import android.view.View;

import com.google.android.material.button.MaterialButton;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.GalleryDetailRequests;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.downloader.DownloadGalleryV2;
import com.theskyc.nreader.async.downloader.DownloadQueue;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;
import com.theskyc.nreader.components.views.ContextActionSheet;
import com.theskyc.nreader.files.DownloadIntegrity;
import com.theskyc.nreader.files.DownloadRepairTarget;
import com.theskyc.nreader.files.LocalDownloadState;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;

/** Cancelable file inspection followed by an explicit, identity-bound repair command. */
final class GalleryFileActions {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private final View anchor;
    private final GenericGallery gallery;
    private final ContextActionSheet sheet;
    private final BooleanSupplier ownerCurrent;
    private final long restoreGeneration = Login.onlineTagsRestoreGeneration();
    private final long taskGeneration = DownloadTaskStore.generation();
    private final MaterialButton check;
    private final MaterialButton start;
    private Future<?> read;
    private GalleryDetailRequests.Subscription metadataRequest;
    private File folder;
    private DownloadRepairTarget target;
    private Gallery metadata;
    private List<Integer> pages;

    GalleryFileActions(View anchor, GenericGallery gallery, File directory, boolean repair, BooleanSupplier current) {
        this.anchor = anchor;
        this.gallery = gallery;
        ownerCurrent = current;
        sheet = new ContextActionSheet(anchor, gallery.getTitle());
        sheet.detail(R.string.reader_page_loading);
        check = repair && gallery.getId() > 0 ? sheet.action(R.string.download_repair, this::check) : null;
        start = check == null ? null : sheet.action(R.string.download_repair_start, this::repair);
        if (check != null) check.setEnabled(false);
        if (start != null) start.setEnabled(false);
        sheet.action(android.R.string.ok, sheet::dismiss);
        sheet.onClosed(() -> {
            if (read != null) read.cancel(true);
            if (metadataRequest != null) metadataRequest.cancelRequest();
        });
        sheet.show();
        read = WORKER.submit(() -> {
            try {
                File found = directory != null ? directory : Global.findGalleryFolder(anchor.getContext(), gallery.getId());
                boolean available = found != null && found.isDirectory() && found.canRead();
                DownloadIntegrity.Result result = DownloadIntegrity.inspect(found);
                DownloadRepairTarget captured = null;
                if (found != null && gallery.getId() > 0) {
                    try { captured = new DownloadRepairTarget(found, gallery.getId()); }
                    catch (IOException unavailable) { /* Readable external copies can lack a repair marker. */ }
                }
                DownloadRepairTarget identity = captured;
                MAIN.post(() -> {
                    if (!current()) return;
                    folder = found;
                    target = identity;
                    sheet.detail(available ? stateLabel(result.state) : R.string.reader_page_unavailable);
                    if (check != null) check.setEnabled(identity != null);
                });
            } catch (RuntimeException error) { failed(error); }
        });
    }

    private boolean current() {
        return sheet.isShowing() && ownerCurrent.getAsBoolean()
            && restoreGeneration == Login.onlineTagsRestoreGeneration() && !Login.isRestoringTagData()
            && taskGeneration == DownloadTaskStore.generation();
    }

    private void check() {
        if (!current() || target == null) return;
        for (GalleryDownloaderV2 task : DownloadQueue.getDownloaders()) {
            if (task.getId() == gallery.getId() && task.getStatus() != GalleryDownloaderV2.Status.FINISHED) {
                sheet.detail(R.string.download_conflicting_task);
                return;
            }
        }
        check.setEnabled(false);
        start.setEnabled(false);
        pages = null;
        sheet.detail(R.string.reader_page_loading);
        read = WORKER.submit(() -> {
            try {
                if (!target.isCurrent() || Global.DOWNLOADFOLDER == null
                    || !folder.getCanonicalPath().startsWith(Global.DOWNLOADFOLDER.getCanonicalPath() + File.separator))
                    throw new IOException("Repair target is unavailable");
                Gallery saved = gallery instanceof Gallery ? (Gallery) gallery
                    : Queries.GalleryTable.galleryFromId(anchor.getContext(), gallery.getId());
                if (complete(saved)) inspect(saved);
                else MAIN.post(() -> { if (current()) requestMetadata(); });
            } catch (IOException | RuntimeException error) { failed(error); }
        });
    }

    private static boolean complete(Gallery value) {
        return value != null && value.isValid() && value.getPageCount() > 0 && !value.getGalleryData().isIncomplete();
    }

    private void requestMetadata() {
        metadataRequest = GalleryDetailRequests.open(anchor.getContext(), gallery.getId(), new GalleryDetailRequests.Callback() {
            @Override public void onSuccess(List<GenericGallery> galleries) {
                MAIN.post(() -> {
                    if (!current()) return;
                    if (galleries.size() == 1 && galleries.get(0) instanceof Gallery
                        && galleries.get(0).getId() == gallery.getId() && complete((Gallery) galleries.get(0)))
                        read = WORKER.submit(() -> inspect((Gallery) galleries.get(0)));
                    else failed(new IOException("Repair metadata is incomplete"));
                });
            }
            @Override public void onRelated(List<SimpleGallery> related) { }
            @Override public void onFailure(Exception error) { failed(error); }
            @Override public void onEnd() { }
        });
    }

    private void inspect(Gallery resolved) {
        try {
            if (!target.isCurrent()) { failed(new IOException("Repair target changed")); return; }
            DownloadIntegrity.Result result = DownloadIntegrity.inspect(folder);
            boolean valid = target.isCurrent() && result.state != LocalDownloadState.UNVERIFIED;
            MAIN.post(() -> {
                if (!current()) return;
                check.setEnabled(true);
                if (!valid) { sheet.detail(R.string.download_repair_unavailable); return; }
                metadata = resolved;
                pages = new ArrayList<>(result.missing);
                pages.addAll(result.damaged);
                sheet.detail(anchor.getContext().getString(R.string.download_repair_pages,
                    result.missing.size(), android.text.TextUtils.join(", ", result.missing),
                    result.damaged.size(), android.text.TextUtils.join(", ", result.damaged)));
                start.setEnabled(result.needsRepair());
            });
        } catch (RuntimeException error) { failed(error); }
    }

    private void repair() {
        if (!current() || pages == null || pages.isEmpty() || metadata == null) return;
        DownloadGalleryV2.repair(anchor.getContext(), metadata, target, pages, taskGeneration);
        sheet.dismiss();
    }

    private void failed(Exception error) {
        LogUtility.w("Unable to inspect captured local files", error);
        MAIN.post(() -> {
            if (!current()) return;
            sheet.detail(R.string.context_state_failed);
            if (check != null) check.setEnabled(target != null);
        });
    }

    private static int stateLabel(LocalDownloadState state) {
        switch (state) {
            case COMPLETE: return R.string.state_download_complete;
            case PARTIAL: return R.string.state_download_partial;
            case DAMAGED: return R.string.state_download_damaged;
            default: return R.string.state_download_unverified_help;
        }
    }
}
