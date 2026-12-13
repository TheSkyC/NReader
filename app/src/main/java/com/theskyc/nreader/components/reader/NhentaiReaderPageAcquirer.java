// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.source.PageReference;
import com.theskyc.nreader.files.GalleryFolder;
import com.theskyc.nreader.files.PageFile;

import java.io.IOException;
import java.util.Objects;

/** Preserves NH's existing local-first page resolution for source-pinned sessions. */
public final class NhentaiReaderPageAcquirer implements ReaderPageAcquirer {
    private final GenericGallery gallery;
    @Nullable private final GalleryFolder directory;
    private final boolean localOnly;

    public NhentaiReaderPageAcquirer(@NonNull Gallery gallery, @Nullable GalleryFolder directory) {
        this(gallery, directory, false);
    }

    public NhentaiReaderPageAcquirer(@NonNull GenericGallery gallery, @Nullable GalleryFolder directory,
                                     boolean localOnly) {
        this.gallery = Objects.requireNonNull(gallery, "gallery");
        this.directory = directory;
        this.localOnly = localOnly;
    }

    @NonNull
    @Override
    public ReaderPage acquire(@NonNull PageReference page, @NonNull CancellationSignal cancellationSignal)
        throws IOException {
        Objects.requireNonNull(page, "page");
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        if (cancellationSignal.isCanceled()) throw new IOException("Page acquisition was cancelled");
        if (page.ordinal() > gallery.getPageCount()) throw new IOException("Page is outside the NH manifest");
        int zeroBasedPosition = Math.toIntExact(page.ordinal() - 1);
        PageFile localPage = directory == null ? null : directory.getPage((int) page.ordinal());
        if (localPage != null && localPage.isFile()) return ReaderPage.local(localPage);
        if (localOnly) throw new IOException("A page is missing from the local NH copy");
        if (!(gallery instanceof Gallery)) throw new IOException("Remote NH pages are unavailable");
        return ReaderPage.remote(((Gallery) gallery).getPageUrl(zeroBasedPosition));
    }
}
