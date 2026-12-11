// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.UnitKey;

import java.util.Objects;

/** Persistable download state for one source-owned reading unit. */
public final class SourceDownloadTask {
    public enum State { QUEUED, DOWNLOADING, PAUSED, FAILED, COMPLETE }

    private final String taskId;
    private final UnitKey unitKey;
    private final String title;
    @Nullable private final String coverUrl;
    private final State state;
    private final int completedPages;
    private final int totalPages;
    @Nullable private final String failureCode;
    private final long createdAt;
    private final long updatedAt;
    private final int revision;
    @Nullable private final String claimId;

    SourceDownloadTask(@NonNull String taskId, @NonNull UnitKey unitKey, @NonNull String title,
                       @Nullable String coverUrl, @NonNull State state, int completedPages,
                       int totalPages, @Nullable String failureCode, long createdAt, long updatedAt,
                       int revision, @Nullable String claimId) {
        this.taskId = requireTaskId(taskId);
        this.unitKey = Objects.requireNonNull(unitKey, "unitKey");
        this.title = requireText(title, "title", 512);
        this.coverUrl = coverUrl == null ? null : requireText(coverUrl, "coverUrl", 4096);
        this.state = Objects.requireNonNull(state, "state");
        if (completedPages < 0 || totalPages < 0 || completedPages > totalPages) {
            throw new IllegalArgumentException("Invalid downloaded page counts");
        }
        if (updatedAt < createdAt || createdAt < 0) throw new IllegalArgumentException("Invalid task timestamps");
        if (revision < 0) throw new IllegalArgumentException("Invalid task revision");
        if (claimId != null && !claimId.matches("[0-9a-f]{32}")) throw new IllegalArgumentException("Invalid task claim");
        this.completedPages = completedPages;
        this.totalPages = totalPages;
        this.failureCode = failureCode == null ? null : requireText(failureCode, "failureCode", 64);
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.revision = revision;
        this.claimId = claimId;
    }

    @NonNull public String taskId() { return taskId; }
    @NonNull public UnitKey unitKey() { return unitKey; }
    @NonNull public String title() { return title; }
    @Nullable public String coverUrl() { return coverUrl; }
    @NonNull public State state() { return state; }
    public int completedPages() { return completedPages; }
    public int totalPages() { return totalPages; }
    @Nullable public String failureCode() { return failureCode; }
    public long createdAt() { return createdAt; }
    public long updatedAt() { return updatedAt; }
    public int revision() { return revision; }
    @Nullable public String claimId() { return claimId; }

    private static String requireTaskId(String value) {
        if (value == null || !value.matches("[0-9a-f]{32}")) throw new IllegalArgumentException("Invalid task identifier");
        return value;
    }

    private static String requireText(String value, String name, int maxLength) {
        Objects.requireNonNull(value, name);
        String normalized = value.trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) throw new IllegalArgumentException("Invalid " + name);
        for (int index = 0; index < normalized.length(); index++) {
            if (Character.isISOControl(normalized.charAt(index))) throw new IllegalArgumentException("Invalid " + name);
        }
        return normalized;
    }
}
