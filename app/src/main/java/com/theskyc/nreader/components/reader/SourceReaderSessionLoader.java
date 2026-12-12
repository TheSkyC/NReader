// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;

import java.io.IOException;

/** Loads a source-qualified unit into the common reader session model. */
public interface SourceReaderSessionLoader {
    @NonNull SourceId sourceId();

    @NonNull
    @WorkerThread
    ReaderSession load(@NonNull UnitKey unitKey, @NonNull String title,
                       @NonNull CancellationSignal cancellationSignal) throws IOException;
}
