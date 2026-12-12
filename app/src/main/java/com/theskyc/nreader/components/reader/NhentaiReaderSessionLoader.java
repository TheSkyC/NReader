// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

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
import com.theskyc.nreader.files.GalleryFolder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Objects;

/** Builds a shared reader session from NH detail data already resolved by the legacy detail flow. */
public final class NhentaiReaderSessionLoader implements SourceReaderSessionLoader {
    private final Gallery gallery;
    @Nullable private final GalleryFolder directory;

    public NhentaiReaderSessionLoader(@NonNull Gallery gallery, @Nullable GalleryFolder directory) {
        this.gallery = Objects.requireNonNull(gallery, "gallery");
        this.directory = directory == null ? gallery.getGalleryFolder() : directory;
        if (gallery.getId() <= 0) throw new IllegalArgumentException("Expected an online NH gallery");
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
        WorkKey expectedWork = new WorkKey(SourceId.NHENTAI, Integer.toString(gallery.getId()));
        if (!expectedWork.equals(unitKey.workKey()) || !unitKey.isDefaultUnit())
            throw new IllegalArgumentException("Expected the default unit for this NH gallery");
        cancellationSignal.throwIfCanceled();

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
