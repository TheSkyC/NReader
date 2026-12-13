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
    @Nullable private final String coverUrl;
    @Nullable private final String description;
    @NonNull private final List<String> contributors;
    @NonNull private final List<String> tags;
    @NonNull private final List<String> categories;
    @Nullable private final CharSequence summaryFacts;
    @NonNull private final DirectorySnapshot directory;
    @NonNull private final List<WorkDetailPreviewPage> previewPages;

    public WorkDetailContent(@NonNull WorkKey workKey, @NonNull String title,
                             @Nullable String description, @NonNull List<String> contributors,
                             @NonNull List<String> tags, @Nullable CharSequence summaryFacts,
                             @NonNull DirectorySnapshot directory) {
        this(workKey, title, null, description, contributors, tags,
            Collections.emptyList(), summaryFacts, directory, Collections.emptyList());
    }

    public WorkDetailContent(@NonNull WorkKey workKey, @NonNull String title,
                             @Nullable String coverUrl, @Nullable String description,
                             @NonNull List<String> contributors, @NonNull List<String> tags,
                             @Nullable CharSequence summaryFacts,
                             @NonNull DirectorySnapshot directory) {
        this(workKey, title, coverUrl, description, contributors, tags,
            Collections.emptyList(), summaryFacts, directory, Collections.emptyList());
    }

    public WorkDetailContent(@NonNull WorkKey workKey, @NonNull String title,
                             @Nullable String coverUrl, @Nullable String description,
                             @NonNull List<String> contributors, @NonNull List<String> tags,
                             @NonNull List<String> categories,
                             @Nullable CharSequence summaryFacts,
                             @NonNull DirectorySnapshot directory) {
        this(workKey, title, coverUrl, description, contributors, tags, categories,
            summaryFacts, directory, Collections.emptyList());
    }

    public WorkDetailContent(@NonNull WorkKey workKey, @NonNull String title,
                             @Nullable String coverUrl, @Nullable String description,
                             @NonNull List<String> contributors, @NonNull List<String> tags,
                             @NonNull List<String> categories,
                             @Nullable CharSequence summaryFacts,
                             @NonNull DirectorySnapshot directory,
                             @NonNull List<WorkDetailPreviewPage> previewPages) {
        this.workKey = Objects.requireNonNull(workKey, "workKey");
        this.title = Objects.requireNonNull(title, "title");
        this.coverUrl = coverUrl;
        this.description = description;
        this.contributors = immutableCopy(contributors, "contributors");
        this.tags = immutableCopy(tags, "tags");
        this.categories = immutableCopy(categories, "categories");
        this.summaryFacts = summaryFacts;
        this.directory = Objects.requireNonNull(directory, "directory");
        this.previewPages = Collections.unmodifiableList(new ArrayList<>(
            Objects.requireNonNull(previewPages, "previewPages")));
        if (!workKey.equals(directory.workKey())) {
            throw new IllegalArgumentException("Directory belongs to another work");
        }
    }

    @NonNull private static List<String> immutableCopy(@NonNull List<String> values, String name) {
        Objects.requireNonNull(values, name);
        List<String> copy = new ArrayList<>(values.size());
        for (String value : values) {
            if (value == null) continue;
            String normalized = value.trim();
            if (!normalized.isEmpty()) copy.add(normalized);
        }
        return Collections.unmodifiableList(copy);
    }

    @NonNull public WorkKey workKey() { return workKey; }
    @NonNull public String title() { return title; }
    @Nullable public String coverUrl() { return coverUrl; }
    @Nullable public String description() { return description; }
    @NonNull public List<String> contributors() { return contributors; }
    @NonNull public List<String> tags() { return tags; }
    @NonNull public List<String> categories() { return categories; }
    @Nullable public CharSequence summaryFacts() { return summaryFacts; }
    @NonNull public DirectorySnapshot directory() { return directory; }
    @NonNull public List<WorkDetailPreviewPage> previewPages() { return previewPages; }
}
