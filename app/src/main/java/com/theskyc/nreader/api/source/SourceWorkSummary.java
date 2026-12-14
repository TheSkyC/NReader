// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/** Small, source-qualified card model suitable for Explore, search and local projections. */
public final class SourceWorkSummary {
    private final WorkKey key;
    private final String title;
    @Nullable private final String subtitle;
    @Nullable private final Uri cover;

    public SourceWorkSummary(@NonNull WorkKey key, @NonNull String title,
                             @Nullable String subtitle, @Nullable Uri cover) {
        this.key = Objects.requireNonNull(key, "key");
        this.title = WorkKey.requireNativeId(title);
        this.subtitle = subtitle == null || subtitle.trim().isEmpty() ? null : subtitle.trim();
        this.cover = cover;
    }

    @NonNull public WorkKey key() { return key; }
    @NonNull public String title() { return title; }
    @Nullable public String subtitle() { return subtitle; }
    @Nullable public Uri cover() { return cover; }
}
