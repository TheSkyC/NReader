// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.NonNull;

import java.util.Objects;

/** User-visible metadata for a bundled source. */
public final class SourceDescriptor {
    private final SourceId id;
    private final int displayNameResource;
    private final boolean available;
    private final boolean enabledByDefault;
    private final int capabilitiesResource;
    private final int accessResource;
    private final int accountResource;

    public SourceDescriptor(@NonNull SourceId id, int displayNameResource, boolean available) {
        this(id, displayNameResource, available, available);
    }

    public SourceDescriptor(@NonNull SourceId id, int displayNameResource, boolean available,
                            boolean enabledByDefault) {
        this(id, displayNameResource, available, enabledByDefault, 0, 0, 0);
    }

    public SourceDescriptor(@NonNull SourceId id, int displayNameResource, boolean available,
                            boolean enabledByDefault, int capabilitiesResource,
                            int accessResource, int accountResource) {
        this.id = Objects.requireNonNull(id, "id");
        if (displayNameResource == 0) throw new IllegalArgumentException("Display name is required");
        this.displayNameResource = displayNameResource;
        this.available = available;
        this.enabledByDefault = enabledByDefault;
        this.capabilitiesResource = capabilitiesResource;
        this.accessResource = accessResource;
        this.accountResource = accountResource;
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

    public boolean isEnabledByDefault() {
        return enabledByDefault;
    }

    public int capabilitiesResource() {
        return capabilitiesResource;
    }

    public int accessResource() {
        return accessResource;
    }

    public int accountResource() {
        return accountResource;
    }
}
