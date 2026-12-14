// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.explore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.SourcePage;
import com.theskyc.nreader.api.source.SourceWorkSummary;
import com.theskyc.nreader.api.source.WorkKey;

import java.util.Objects;

/** Normalized page of source works and an optional direct-work search result. */
public final class SourceExplorePage {
    private final SourcePage<SourceWorkSummary> page;
    @Nullable private final WorkKey directWork;

    public SourceExplorePage(@NonNull SourcePage<SourceWorkSummary> page, @Nullable WorkKey directWork) {
        this.page = Objects.requireNonNull(page, "page");
        this.directWork = directWork;
    }

    @NonNull public SourcePage<SourceWorkSummary> page() { return page; }
    @Nullable public WorkKey directWork() { return directWork; }
}
