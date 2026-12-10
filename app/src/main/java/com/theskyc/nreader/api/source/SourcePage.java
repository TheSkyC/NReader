// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Immutable source result page with an opaque continuation owned by its request. */
public final class SourcePage<T> {
    private static final int MAX_CONTINUATION_LENGTH = 2048;
    private final List<T> items;
    @Nullable private final String continuation;
    @Nullable private final Long total;

    public SourcePage(@NonNull List<T> items, @Nullable String continuation, @Nullable Long total) {
        Objects.requireNonNull(items, "items");
        if (continuation != null && (continuation.isEmpty() || continuation.length() > MAX_CONTINUATION_LENGTH)) {
            throw new IllegalArgumentException("Invalid continuation token");
        }
        if (total != null && total < 0) throw new IllegalArgumentException("Negative result total");
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
        this.continuation = continuation;
        this.total = total;
    }

    @NonNull public List<T> items() { return items; }
    @Nullable public String continuation() { return continuation; }
    @Nullable public Long total() { return total; }
}
