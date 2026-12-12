// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.source.PageReference;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.components.detail.NhentaiGalleryRepository;
import com.theskyc.nreader.files.GalleryFolder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Objects;

/** Builds a shared reader session from the requested NH default unit. */
public final class NhentaiReaderSessionLoader implements SourceReaderSessionLoader {
    @Nullable private final NhentaiGalleryRepository galleries;
    @Nullable private final Gallery seededGallery;
    @Nullable private final GalleryFolder seededDirectory;

    public NhentaiReaderSessionLoader(@NonNull Context context) {
        galleries = new NhentaiGalleryRepository(Objects.requireNonNull(context, "context"));
        seededGallery = null;
        seededDirectory = null;
    }

    NhentaiReaderSessionLoader(@NonNull Gallery gallery, @Nullable GalleryFolder directory) {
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
}
