// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;
import com.theskyc.nreader.api.components.GenericGallery;

/** Small, source-qualified card model suitable for Explore, search and local projections. */
public final class SourceWorkSummary {
    private final WorkKey key;
    private final String title;
    @Nullable private final String subtitle;
    @Nullable private final Uri cover;
    @Nullable private final GenericGallery legacySeed;

    public SourceWorkSummary(@NonNull WorkKey key, @NonNull String title,
                             @Nullable String subtitle, @Nullable Uri cover) {
        this(key, title, subtitle, cover, null);
    }

    public SourceWorkSummary(@NonNull WorkKey key, @NonNull String title,
                             @Nullable String subtitle, @Nullable Uri cover,
                             @Nullable GenericGallery legacySeed) {
        this.key = Objects.requireNonNull(key, "key");
        this.title = WorkKey.requireNativeId(title);
        this.subtitle = subtitle == null || subtitle.trim().isEmpty() ? null : subtitle.trim();
        this.cover = cover;
        this.legacySeed = legacySeed;
    }

    @NonNull public WorkKey key() { return key; }
    @NonNull public String title() { return title; }
    @Nullable public String subtitle() { return subtitle; }
    @Nullable public Uri cover() { return cover; }
    @Nullable public GenericGallery legacySeed() { return legacySeed; }
}
