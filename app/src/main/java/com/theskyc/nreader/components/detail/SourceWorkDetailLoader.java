// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.detail;

import android.os.CancellationSignal;
import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.WorkDetailContent;
import com.theskyc.nreader.api.source.WorkKey;

import java.io.IOException;

/** Loads normalized detail content for one source-qualified work. */
public interface SourceWorkDetailLoader {
    @NonNull SourceId sourceId();

    @Nullable
    @WorkerThread
    WorkDetailContent load(@NonNull WorkKey workKey,
                           @NonNull CancellationSignal cancellationSignal) throws IOException;

    @Nullable
    @WorkerThread
    default WorkDetailContent load(@NonNull WorkKey workKey,
                                   @NonNull CancellationSignal cancellationSignal,
                                   @Nullable Intent sourcePayload) throws IOException {
        return load(workKey, cancellationSignal);
    }
}
