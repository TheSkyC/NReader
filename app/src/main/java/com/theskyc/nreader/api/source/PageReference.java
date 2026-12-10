// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.Nullable;

import java.util.Objects;

/** One-based position plus optional provider-stable identity within a manifest. */
public final class PageReference {
    private final long ordinal;
    @Nullable private final String stableId;

    public PageReference(long ordinal, @Nullable String stableId) {
        if (ordinal < 1) throw new IllegalArgumentException("Page ordinals are one-based");
        if (stableId != null) stableId = WorkKey.requireNativeId(stableId);
        this.ordinal = ordinal;
        this.stableId = stableId;
    }

    public long ordinal() { return ordinal; }
    @Nullable public String stableId() { return stableId; }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof PageReference)) return false;
        PageReference page = (PageReference) other;
        return ordinal == page.ordinal && Objects.equals(stableId, page.stableId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(ordinal, stableId);
    }
}
