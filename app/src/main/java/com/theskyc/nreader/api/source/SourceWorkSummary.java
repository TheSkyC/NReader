// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/** Small, source-qualified card model suitable for Explore, search and local projections. */
public final class SourceWorkSummary {
    private static final int MAX_TITLE_LENGTH = 1024;
    private final WorkKey key;
    private final String title;
    @Nullable private final String subtitle;
    @Nullable private final Uri cover;

    public SourceWorkSummary(@NonNull WorkKey key, @NonNull String title,
                             @Nullable String subtitle, @Nullable Uri cover) {
        this.key = Objects.requireNonNull(key, "key");
        this.title = requireTitle(title);
        this.subtitle = subtitle == null || subtitle.trim().isEmpty() ? null : subtitle.trim();
        this.cover = cover;
    }

    @NonNull
    private static String requireTitle(@NonNull String value) {
        Objects.requireNonNull(value, "title");
        String normalized = value.trim();
        if (normalized.isEmpty() || normalized.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("Invalid work title length");
        }
        for (int index = 0; index < normalized.length(); index++) {
            if (Character.isISOControl(normalized.charAt(index))) {
                throw new IllegalArgumentException("Work title contains a control character");
            }
        }
        return normalized;
    }

    @NonNull public WorkKey key() { return key; }
    @NonNull public String title() { return title; }
    @Nullable public String subtitle() { return subtitle; }
    @Nullable public Uri cover() { return cover; }
}
