// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Normalized content used by the shared work-detail presentation. */
public final class WorkDetailContent {
    @NonNull private final WorkKey workKey;
    @NonNull private final String title;
    @Nullable private final String description;
    @NonNull private final List<String> contributors;
    @NonNull private final List<String> tags;
    @Nullable private final Long views;
    @Nullable private final Long likes;
    @Nullable private final Long comments;
    @NonNull private final DirectorySnapshot directory;

    public WorkDetailContent(@NonNull WorkKey workKey, @NonNull String title,
                             @Nullable String description, @NonNull List<String> contributors,
                             @NonNull List<String> tags, @Nullable Long views,
                             @Nullable Long likes, @Nullable Long comments,
                             @NonNull DirectorySnapshot directory) {
        this.workKey = Objects.requireNonNull(workKey, "workKey");
        this.title = Objects.requireNonNull(title, "title");
        this.description = description;
        this.contributors = immutableCopy(contributors, "contributors");
        this.tags = immutableCopy(tags, "tags");
        this.views = views;
        this.likes = likes;
        this.comments = comments;
        this.directory = Objects.requireNonNull(directory, "directory");
        if (!workKey.equals(directory.workKey())) {
            throw new IllegalArgumentException("Directory belongs to another work");
        }
    }

    @NonNull private static List<String> immutableCopy(@NonNull List<String> values, String name) {
        Objects.requireNonNull(values, name);
        return Collections.unmodifiableList(new ArrayList<>(values));
    }

    @NonNull public WorkKey workKey() { return workKey; }
    @NonNull public String title() { return title; }
    @Nullable public String description() { return description; }
    @NonNull public List<String> contributors() { return contributors; }
    @NonNull public List<String> tags() { return tags; }
    @Nullable public Long views() { return views; }
    @Nullable public Long likes() { return likes; }
    @Nullable public Long comments() { return comments; }
    @NonNull public DirectorySnapshot directory() { return directory; }
}
