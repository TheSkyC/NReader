// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.explore;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import java.util.Objects;

/** A localized source-provided section rendered by the shared Explore host. */
public final class SourceExploreSection {
    private final String id;
    @StringRes private final int titleResource;

    public SourceExploreSection(@NonNull String id, @StringRes int titleResource) {
        this.id = Objects.requireNonNull(id, "id");
        if (id.isEmpty() || titleResource == 0) throw new IllegalArgumentException("Section metadata is required");
        this.titleResource = titleResource;
    }

    @NonNull public String id() { return id; }
    @StringRes public int titleResource() { return titleResource; }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof SourceExploreSection)) return false;
        SourceExploreSection section = (SourceExploreSection) other;
        return titleResource == section.titleResource && id.equals(section.id);
    }

    @Override
    public int hashCode() {
        return 31 * id.hashCode() + titleResource;
    }
}
