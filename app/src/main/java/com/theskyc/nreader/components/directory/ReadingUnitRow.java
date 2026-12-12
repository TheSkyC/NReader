// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.directory;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.UnitKey;

import java.util.Objects;

/** Localized, source-neutral presentation state for one row in a reading directory. */
public final class ReadingUnitRow {
    public enum DownloadAction { HIDDEN, DOWNLOAD, COMPLETE }

    @NonNull private final UnitKey key;
    @NonNull private final String title;
    @Nullable private final String progress;
    @Nullable private final String downloadState;
    @NonNull private final DownloadAction downloadAction;
    @Nullable private final String downloadActionLabel;

    public ReadingUnitRow(@NonNull UnitKey key, @NonNull String title, @Nullable String progress,
                          @Nullable String downloadState, @NonNull DownloadAction downloadAction,
                          @Nullable String downloadActionLabel) {
        this.key = Objects.requireNonNull(key, "key");
        this.title = requireText(title, "title");
        this.progress = normalize(progress);
        this.downloadState = normalize(downloadState);
        this.downloadAction = Objects.requireNonNull(downloadAction, "downloadAction");
        this.downloadActionLabel = normalize(downloadActionLabel);
        if (downloadAction == DownloadAction.DOWNLOAD && this.downloadActionLabel == null) {
            throw new IllegalArgumentException("An available download action needs an accessible label");
        }
    }

    @NonNull public UnitKey key() { return key; }
    @NonNull public String title() { return title; }
    @Nullable public String progress() { return progress; }
    @Nullable public String downloadState() { return downloadState; }
    @NonNull public DownloadAction downloadAction() { return downloadAction; }
    @Nullable public String downloadActionLabel() { return downloadActionLabel; }

    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        String normalized = value.trim();
        if (normalized.isEmpty()) throw new IllegalArgumentException(field + " is empty");
        return normalized;
    }

    @Nullable private static String normalize(@Nullable String value) {
        if (value == null) return null;
        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }
}
