// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/** Source-neutral display and ordering data for one reading unit. */
public final class ReadingUnit {
    private static final int MAX_TITLE_LENGTH = 1024;
    private final UnitKey key;
    @Nullable
    private final String title;
    private final long readingOrder;
    private final UnitAccess access;
    @Nullable
    private final Long pageCount;

    public ReadingUnit(@NonNull UnitKey key, @Nullable String title, long readingOrder,
                       @NonNull UnitAccess access, @Nullable Long pageCount) {
        this.key = Objects.requireNonNull(key, "key");
        this.title = title == null ? null : requireTitle(title);
        this.readingOrder = readingOrder;
        this.access = Objects.requireNonNull(access, "access");
        if (pageCount != null && pageCount < 0) throw new IllegalArgumentException("Negative page count");
        this.pageCount = pageCount;
    }

    @Nullable
    public UnitKey key() {
        return key;
    }

    @Nullable
    public String title() {
        return title;
    }

    @NonNull
    private static String requireTitle(@NonNull String value) {
        String normalized = value.trim();
        if (normalized.isEmpty() || normalized.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("Invalid reading-unit title length");
        }
        for (int index = 0; index < normalized.length(); index++) {
            if (Character.isISOControl(normalized.charAt(index))) {
                throw new IllegalArgumentException("Reading-unit title contains a control character");
            }
        }
        return normalized;
    }

    public long readingOrder() {
        return readingOrder;
    }

    @NonNull
    public UnitAccess access() {
        return access;
    }

    @Nullable
    public Long pageCount() {
        return pageCount;
    }
}
