// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.UnitKey;

import java.util.Objects;

/** A JM native photo chapter and its ordered image filenames. */
public final class JmChapterManifest {
    private final UnitKey unitKey;
    private final SourcePageManifest pages;

    JmChapterManifest(@NonNull UnitKey unitKey, @NonNull SourcePageManifest pages) {
        this.unitKey = Objects.requireNonNull(unitKey, "unitKey");
        this.pages = Objects.requireNonNull(pages, "pages");
        if (!unitKey.equals(pages.unitKey())) throw new IllegalArgumentException("Page manifest belongs to another unit");
    }

    @NonNull public UnitKey unitKey() { return unitKey; }
    @NonNull public SourcePageManifest pages() { return pages; }
}
