// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import androidx.annotation.NonNull;

import java.util.function.LongConsumer;

/** Measures one visible target at a time using a caller-supplied monotonic clock. */
public final class ReaderVisibleWaitTracker {
    private final LongConsumer onSample;
    private boolean pending;
    private long startedAt;

    public ReaderVisibleWaitTracker(@NonNull LongConsumer onSample) {
        this.onSample = onSample;
    }

    public void begin(long now, boolean ready, boolean failed) {
        pending = !failed;
        startedAt = now;
        update(now, ready, failed);
    }

    public void update(long now, boolean ready, boolean failed) {
        if (!pending) return;
        if (failed || now < startedAt) {
            pending = false;
        } else if (ready) {
            pending = false;
            onSample.accept(now - startedAt);
        }
    }

    public void cancel() {
        pending = false;
    }
}
