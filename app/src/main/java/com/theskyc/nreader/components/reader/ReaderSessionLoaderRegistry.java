// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.SourceId;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable source-to-reader-session loader registry. */
public final class ReaderSessionLoaderRegistry {
    private final Map<SourceId, SourceReaderSessionLoader> loaders;
    private final List<SourceReaderSessionLoader> orderedLoaders;

    public ReaderSessionLoaderRegistry(@NonNull Collection<? extends SourceReaderSessionLoader> loaders) {
        Objects.requireNonNull(loaders, "loaders");
        Map<SourceId, SourceReaderSessionLoader> bySource = new LinkedHashMap<>();
        for (SourceReaderSessionLoader loader : loaders) {
            Objects.requireNonNull(loader, "loader");
            if (bySource.put(loader.sourceId(), loader) != null) {
                throw new IllegalArgumentException("Duplicate reader loader for source: " + loader.sourceId());
            }
        }
        this.loaders = Collections.unmodifiableMap(bySource);
        this.orderedLoaders = Collections.unmodifiableList(new ArrayList<>(bySource.values()));
    }

    @Nullable
    public SourceReaderSessionLoader find(@NonNull SourceId sourceId) {
        return loaders.get(Objects.requireNonNull(sourceId, "sourceId"));
    }

    @NonNull
    public SourceReaderSessionLoader require(@NonNull SourceId sourceId) {
        SourceReaderSessionLoader loader = find(sourceId);
        if (loader == null) throw new IllegalArgumentException("No reader loader for source: " + sourceId);
        return loader;
    }

    @NonNull
    public List<SourceReaderSessionLoader> all() {
        return orderedLoaders;
    }
}
