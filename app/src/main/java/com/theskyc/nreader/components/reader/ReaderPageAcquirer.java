// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.source.PageReference;

import java.io.File;
import java.io.IOException;

/** Acquires one page from a source-pinned reader session. */
public interface ReaderPageAcquirer {
    @NonNull
    File acquire(@NonNull PageReference page, @NonNull CancellationSignal cancellationSignal) throws IOException;
}
