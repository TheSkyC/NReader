// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable registry of the source descriptors shipped by the application. */
public final class SourceRegistry {
    private final Map<SourceId, SourceDescriptor> descriptors;
    private final List<SourceDescriptor> orderedDescriptors;

    public SourceRegistry(@NonNull List<SourceDescriptor> descriptors) {
        Objects.requireNonNull(descriptors, "descriptors");
        Map<SourceId, SourceDescriptor> byId = new LinkedHashMap<>();
        for (SourceDescriptor descriptor : descriptors) {
            Objects.requireNonNull(descriptor, "descriptor");
            if (byId.put(descriptor.id(), descriptor) != null) {
                throw new IllegalArgumentException("Duplicate source identifier: " + descriptor.id());
            }
        }
        this.descriptors = Collections.unmodifiableMap(byId);
        this.orderedDescriptors = Collections.unmodifiableList(new ArrayList<>(byId.values()));
    }

    @Nullable
    public SourceDescriptor find(@NonNull SourceId id) {
        return descriptors.get(Objects.requireNonNull(id, "id"));
    }

    @NonNull
    public List<SourceDescriptor> all() {
        return orderedDescriptors;
    }

    @NonNull
    public static SourceRegistry bundled(@NonNull SourceDescriptor nhentai,
                                         @NonNull SourceDescriptor jmcomic) {
        if (!nhentai.id().equals(SourceId.NHENTAI) || !jmcomic.id().equals(SourceId.JMCOMIC)) {
            throw new IllegalArgumentException("Bundled source descriptors have unexpected identifiers");
        }
        return new SourceRegistry(java.util.Arrays.asList(nhentai, jmcomic));
    }
}
