// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.source.PageReference;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.components.detail.NhentaiGalleryRepository;
import com.theskyc.nreader.files.GalleryFolder;
import com.theskyc.nreader.async.database.SourceDownloadTask;
import com.theskyc.nreader.async.database.SourceDownloadTaskStore;
import com.theskyc.nreader.files.SourceDownloadFiles;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Objects;

/** Builds a shared reader session from the requested NH default unit. */
public final class NhentaiReaderSessionLoader implements SourceReaderSessionLoader {
    @NonNull private final Context applicationContext;
    @Nullable private final NhentaiGalleryRepository galleries;
    @Nullable private final Gallery seededGallery;
    @Nullable private final GalleryFolder seededDirectory;

    public NhentaiReaderSessionLoader(@NonNull Context context) {
        applicationContext = Objects.requireNonNull(context, "context").getApplicationContext();
        galleries = new NhentaiGalleryRepository(applicationContext);
        seededGallery = null;
        seededDirectory = null;
    }

    NhentaiReaderSessionLoader(@NonNull Gallery gallery, @Nullable GalleryFolder directory) {
        applicationContext = null;
        seededGallery = Objects.requireNonNull(gallery, "gallery");
        seededDirectory = directory == null ? gallery.getGalleryFolder() : directory;
        galleries = null;
    }

    @NonNull
    @Override
    public SourceId sourceId() {
        return SourceId.NHENTAI;
    }

    @NonNull
    @Override
    @WorkerThread
    public ReaderSession load(@NonNull UnitKey unitKey, @NonNull String title,
                              @NonNull CancellationSignal cancellationSignal) throws IOException {
        Objects.requireNonNull(unitKey, "unitKey");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        if (!SourceId.NHENTAI.equals(unitKey.workKey().sourceId()) || !unitKey.isDefaultUnit())
            throw new IllegalArgumentException("Expected the default NH reading unit");
        cancellationSignal.throwIfCanceled();

        android.database.sqlite.SQLiteDatabase database = Database.getDatabase();
        SourceDownloadTask downloaded = database == null ? null : SourceDownloadTaskStore.find(database, unitKey);
        if (downloaded != null && downloaded.state() == SourceDownloadTask.State.COMPLETE) {
            try {
                ReaderSession localSession = new SourceDownloadFiles(applicationContext, downloaded).open(title);
                if (localSession != null) return localSession;
            } catch (IOException invalidLocalCopy) {
                LogUtility.w("A completed NH download failed local verification");
            }
            SourceDownloadTaskStore.invalidateCompleted(database, downloaded, System.currentTimeMillis());
        }

        Gallery gallery;
        GalleryFolder directory;
        if (seededGallery != null) {
            WorkKey expectedWork = new WorkKey(SourceId.NHENTAI, Integer.toString(seededGallery.getId()));
            if (!expectedWork.equals(unitKey.workKey()))
                throw new IllegalArgumentException("Expected the default unit for the seeded NH gallery");
            gallery = seededGallery;
            directory = seededDirectory;
        } else {
            gallery = Objects.requireNonNull(galleries).load(unitKey.workKey().nativeId(), cancellationSignal);
            directory = gallery.getGalleryFolder();
        }
        int pageCount = gallery.getPageCount();
        if (pageCount <= 0) throw new IOException("NH gallery has no readable pages");
        ArrayList<PageReference> pages = new ArrayList<>(pageCount);
        for (int index = 0; index < pageCount; index++) {
            cancellationSignal.throwIfCanceled();
            pages.add(new PageReference(index + 1L, null));
        }
        SourcePageManifest manifest = new SourcePageManifest(unitKey,
            SourcePageManifest.Coverage.COMPLETE, pages);
        return new ReaderSession(unitKey, title, manifest,
            new NhentaiReaderPageAcquirer(gallery, directory));
    }

    @NonNull
    @WorkerThread
    public ReaderSession loadLocal(@NonNull UnitKey unitKey, @NonNull String title,
                                   @NonNull CancellationSignal cancellationSignal) throws IOException {
        if (!SourceId.NHENTAI.equals(unitKey.workKey().sourceId()) || !unitKey.isDefaultUnit())
            throw new IllegalArgumentException("Expected the default NH reading unit");
        cancellationSignal.throwIfCanceled();
        final int galleryId;
        try {
            galleryId = Integer.parseInt(unitKey.workKey().nativeId());
        } catch (NumberFormatException invalidId) {
            throw new IOException("Invalid NH work identifier", invalidId);
        }
        java.io.File folder = com.theskyc.nreader.settings.Global.findGalleryFolder(
            Objects.requireNonNull(applicationContext), galleryId);
        cancellationSignal.throwIfCanceled();
        if (folder == null || !folder.isDirectory()) throw new IOException("Local NH copy was not found");
        LocalGallery local = new LocalGallery(folder);
        if (!local.isValid() || local.getId() != galleryId
            || !isManagedLocalCopy(folder, galleryId, cancellationSignal)) {
            throw new IOException("Local NH copy is incomplete or invalid");
        }
        int pageCount = local.getPageCount();
        if (pageCount <= 0) throw new IOException("Local NH copy has no readable pages");
        ArrayList<PageReference> pages = new ArrayList<>(pageCount);
        for (int index = 0; index < pageCount; index++) {
            cancellationSignal.throwIfCanceled();
            pages.add(new PageReference(index + 1L, null));
        }
        SourcePageManifest manifest = new SourcePageManifest(unitKey,
            SourcePageManifest.Coverage.COMPLETE, pages);
        return new ReaderSession(unitKey, title, manifest,
            new NhentaiReaderPageAcquirer(local, local.getGalleryFolder(), true));
    }

    private boolean isManagedLocalCopy(@NonNull java.io.File folder, int galleryId,
                                       @NonNull CancellationSignal cancellationSignal) {
        try {
            java.nio.file.Path candidate = folder.getCanonicalFile().toPath();
            for (java.io.File root : com.theskyc.nreader.settings.Global.getUsableFolders(
                Objects.requireNonNull(applicationContext))) {
                cancellationSignal.throwIfCanceled();
                java.io.File downloadRoot = new java.io.File(
                    new java.io.File(root, com.theskyc.nreader.settings.Global.MAINFOLDER_NAME),
                    com.theskyc.nreader.settings.Global.DOWNLOADFOLDER_NAME);
                if (candidate.startsWith(downloadRoot.getCanonicalFile().toPath())
                    && candidate.resolve("." + galleryId).toFile().isFile()) return true;
            }
        } catch (java.io.IOException | RuntimeException invalidPath) {
            return false;
        }
        return false;
    }
}
