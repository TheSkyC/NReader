// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.explore;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceId;

import java.io.IOException;
import java.util.List;

/** Source operations and section metadata consumed by the shared Explore host. */
public interface SourceExploreProvider {
    @NonNull SourceId sourceId();
    @NonNull List<SourceExploreSection> sections();
    @StringRes default int loadErrorMessageResource() { return R.string.error_retrieving; }
    @NonNull default String firstPageToken() { return "1"; }
    @NonNull SourceExplorePage browse(@NonNull String sectionId, @Nullable String continuation,
                                      @NonNull CancellationSignal cancellationSignal) throws IOException;
    @NonNull SourceExplorePage search(@NonNull String query, @Nullable String continuation,
                                      @NonNull CancellationSignal cancellationSignal) throws IOException;
}
