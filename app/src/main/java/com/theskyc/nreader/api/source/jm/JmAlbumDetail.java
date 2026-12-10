// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.DirectorySnapshot;
import com.theskyc.nreader.api.source.WorkKey;

import java.util.Objects;
import java.util.List;
import java.util.Collections;
import java.util.ArrayList;

/** Normalized JM album information. Unknown counts remain null and real zeroes remain zero. */
public final class JmAlbumDetail {
    private final WorkKey workKey;
    private final String title;
    @Nullable private final Long views;
    @Nullable private final Long likes;
    @Nullable private final Long comments;
    @Nullable private final String description;
    private final List<String> authors;
    private final List<String> tags;
    private final DirectorySnapshot directory;

    JmAlbumDetail(@NonNull WorkKey workKey, @NonNull String title, @Nullable Long views,
                  @Nullable Long likes, @Nullable Long comments, @Nullable String description,
                  @NonNull List<String> authors, @NonNull List<String> tags,
                  @NonNull DirectorySnapshot directory) {
        this.workKey = Objects.requireNonNull(workKey, "workKey");
        this.title = Objects.requireNonNull(title, "title");
        this.views = views;
        this.likes = likes;
        this.comments = comments;
        this.description = description;
        this.authors = Collections.unmodifiableList(new ArrayList<>(authors));
        this.tags = Collections.unmodifiableList(new ArrayList<>(tags));
        this.directory = Objects.requireNonNull(directory, "directory");
    }

    @NonNull public WorkKey workKey() { return workKey; }
    @NonNull public String title() { return title; }
    @Nullable public Long views() { return views; }
    @Nullable public Long likes() { return likes; }
    @Nullable public Long comments() { return comments; }
    @Nullable public String description() { return description; }
    @NonNull public List<String> authors() { return authors; }
    @NonNull public List<String> tags() { return tags; }
    @NonNull public DirectorySnapshot directory() { return directory; }
}
