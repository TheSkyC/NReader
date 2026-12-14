// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.explore;

import android.os.CancellationSignal;
import android.os.Parcelable;

import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceWorkSummary;

import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/** Foreground feed state retained independently for an Explore source. */
public final class SourceExploreState {
    public final SourceId sourceId;
    public final ArrayList<SourceWorkSummary> works = new ArrayList<>();
    @Nullable public CancellationSignal requestSignal;
    @Nullable public String continuation;
    public String sectionId = "";
    public String query = "";
    public int page;
    public int restorePage = 1;
    public boolean restorePending;
    @Nullable public Parcelable layoutState;
    public boolean loading;
    public boolean requestFailed;
    public final AtomicInteger generation = new AtomicInteger();

    public SourceExploreState(SourceId sourceId) {
        this.sourceId = Objects.requireNonNull(sourceId, "sourceId");
    }
}
