// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.detail;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.WorkDetailContent;
import com.theskyc.nreader.api.source.WorkKey;

import android.os.CancellationSignal;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable source dispatch for shared work-detail loading. */
public final class WorkDetailLoaderRegistry {
    private final Map<SourceId, SourceWorkDetailLoader> loaders;

    public WorkDetailLoaderRegistry(@NonNull List<SourceWorkDetailLoader> sourceLoaders) {
        Objects.requireNonNull(sourceLoaders, "sourceLoaders");
        Map<SourceId, SourceWorkDetailLoader> bySource = new LinkedHashMap<>();
        for (SourceWorkDetailLoader loader : sourceLoaders) {
            Objects.requireNonNull(loader, "loader");
            if (bySource.put(loader.sourceId(), loader) != null) {
                throw new IllegalArgumentException("Duplicate work detail loader: " + loader.sourceId());
            }
        }
        loaders = Collections.unmodifiableMap(bySource);
    }

    @NonNull
    public WorkDetailContent load(@NonNull WorkKey workKey,
                                  @NonNull CancellationSignal cancellationSignal) throws IOException {
        return load(workKey, cancellationSignal, null);
    }

    @NonNull
    public WorkDetailContent load(@NonNull WorkKey workKey,
                                  @NonNull CancellationSignal cancellationSignal,
                                  android.content.Intent sourcePayload) throws IOException {
        Objects.requireNonNull(workKey, "workKey");
        SourceWorkDetailLoader loader = loaders.get(workKey.sourceId());
        if (loader == null) throw new IOException("No detail provider is available for this source");
        WorkDetailContent content = loader.load(workKey, cancellationSignal, sourcePayload);
        if (content == null) throw new IOException("Work was not found");
        if (!workKey.equals(content.workKey())) {
            throw new IOException("Detail provider returned a different work");
        }
        return content;
    }

}
