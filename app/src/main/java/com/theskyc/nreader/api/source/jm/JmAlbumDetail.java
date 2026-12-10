// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.DirectorySnapshot;
import com.theskyc.nreader.api.source.WorkKey;

import java.util.Objects;

/** Normalized JM album information. Unknown counts remain null and real zeroes remain zero. */
public final class JmAlbumDetail {
    private final WorkKey workKey;
    private final String title;
    @Nullable private final Long views;
    @Nullable private final Long likes;
    @Nullable private final Long comments;
    private final DirectorySnapshot directory;

    JmAlbumDetail(@NonNull WorkKey workKey, @NonNull String title, @Nullable Long views,
                  @Nullable Long likes, @Nullable Long comments, @NonNull DirectorySnapshot directory) {
        this.workKey = Objects.requireNonNull(workKey, "workKey");
        this.title = Objects.requireNonNull(title, "title");
        this.views = views;
        this.likes = likes;
        this.comments = comments;
        this.directory = Objects.requireNonNull(directory, "directory");
    }

    @NonNull public WorkKey workKey() { return workKey; }
    @NonNull public String title() { return title; }
    @Nullable public Long views() { return views; }
    @Nullable public Long likes() { return likes; }
    @Nullable public Long comments() { return comments; }
    @NonNull public DirectorySnapshot directory() { return directory; }
}
