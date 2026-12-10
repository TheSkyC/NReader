// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.SourcePage;
import com.theskyc.nreader.api.source.SourceWorkSummary;
import com.theskyc.nreader.api.source.WorkKey;

import java.util.Objects;

/** JM paginated catalogue response, including the provider's direct-ID search match. */
public final class JmCataloguePage {
    private final SourcePage<SourceWorkSummary> page;
    @Nullable private final WorkKey redirectWork;

    JmCataloguePage(@NonNull SourcePage<SourceWorkSummary> page, @Nullable WorkKey redirectWork) {
        this.page = Objects.requireNonNull(page, "page");
        this.redirectWork = redirectWork;
    }

    @NonNull public SourcePage<SourceWorkSummary> page() { return page; }
    @Nullable public WorkKey redirectWork() { return redirectWork; }
}
