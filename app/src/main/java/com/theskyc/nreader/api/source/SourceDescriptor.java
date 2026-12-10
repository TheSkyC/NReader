// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.NonNull;

import java.util.Objects;

/** User-visible metadata for a bundled source. */
public final class SourceDescriptor {
    private final SourceId id;
    private final int displayNameResource;
    private final boolean available;

    public SourceDescriptor(@NonNull SourceId id, int displayNameResource, boolean available) {
        this.id = Objects.requireNonNull(id, "id");
        if (displayNameResource == 0) throw new IllegalArgumentException("Display name is required");
        this.displayNameResource = displayNameResource;
        this.available = available;
    }

    @NonNull
    public SourceId id() {
        return id;
    }

    public int displayNameResource() {
        return displayNameResource;
    }

    public boolean isAvailable() {
        return available;
    }
}
