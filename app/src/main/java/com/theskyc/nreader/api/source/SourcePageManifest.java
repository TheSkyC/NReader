// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Validated ordered page identities for one stable reading unit. */
public final class SourcePageManifest {
    public enum Coverage {
        PARTIAL,
        COMPLETE
    }

    private final UnitKey unitKey;
    private final Coverage coverage;
    private final List<PageReference> pages;

    public SourcePageManifest(@NonNull UnitKey unitKey, @NonNull Coverage coverage,
                              @NonNull List<PageReference> pages) {
        this.unitKey = Objects.requireNonNull(unitKey, "unitKey");
        this.coverage = Objects.requireNonNull(coverage, "coverage");
        Objects.requireNonNull(pages, "pages");
        if (coverage == Coverage.COMPLETE && pages.isEmpty()) {
            throw new IllegalArgumentException("A complete page manifest must contain pages");
        }
        List<PageReference> copy = new ArrayList<>(pages.size());
        Set<String> stableIds = new HashSet<>();
        for (int index = 0; index < pages.size(); index++) {
            PageReference page = Objects.requireNonNull(pages.get(index), "page");
            if (page.ordinal() != index + 1L) throw new IllegalArgumentException("Page ordinals must be contiguous");
            if (page.stableId() != null && !stableIds.add(page.stableId())) {
                throw new IllegalArgumentException("Page manifest contains duplicate stable identities");
            }
            copy.add(page);
        }
        this.pages = Collections.unmodifiableList(copy);
    }

    @NonNull public UnitKey unitKey() { return unitKey; }
    @NonNull public Coverage coverage() { return coverage; }
    @NonNull public List<PageReference> pages() { return pages; }
}
