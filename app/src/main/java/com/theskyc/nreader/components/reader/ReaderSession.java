// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.source.PageReference;
import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.UnitKey;

import java.io.IOException;
import java.util.Objects;

/** Immutable reader context pinned to one source unit and its page manifest. */
public final class ReaderSession {
    private final UnitKey unitKey;
    private final String title;
    private final SourcePageManifest manifest;
    private final ReaderPageAcquirer pageAcquirer;

    public ReaderSession(@NonNull UnitKey unitKey, @NonNull String title,
                         @NonNull SourcePageManifest manifest,
                         @NonNull ReaderPageAcquirer pageAcquirer) {
        this.unitKey = Objects.requireNonNull(unitKey, "unitKey");
        this.title = Objects.requireNonNull(title, "title");
        this.manifest = Objects.requireNonNull(manifest, "manifest");
        this.pageAcquirer = Objects.requireNonNull(pageAcquirer, "pageAcquirer");
        if (!unitKey.equals(manifest.unitKey())) {
            throw new IllegalArgumentException("Reader manifest belongs to another unit");
        }
    }

    @NonNull
    public UnitKey unitKey() {
        return unitKey;
    }

    @NonNull
    public String title() {
        return title;
    }

    @NonNull
    public SourcePageManifest manifest() {
        return manifest;
    }

    public int pageCount() {
        return manifest.pages().size();
    }

    @NonNull
    public PageReference pageAt(int zeroBasedPosition) {
        if (zeroBasedPosition < 0 || zeroBasedPosition >= manifest.pages().size()) {
            throw new IndexOutOfBoundsException("Reader page position is outside the pinned manifest");
        }
        return manifest.pages().get(zeroBasedPosition);
    }

    @NonNull
    @WorkerThread
    public ReaderPage acquirePage(int zeroBasedPosition, @NonNull CancellationSignal cancellationSignal)
        throws IOException {
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        return Objects.requireNonNull(pageAcquirer.acquire(pageAt(zeroBasedPosition), cancellationSignal),
            "acquiredPage");
    }
}
