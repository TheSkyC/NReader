// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.NonNull;

import java.util.Objects;
import java.util.regex.Pattern;

/** Stable identifier for a built-in content source. */
public final class SourceId {
    private static final Pattern VALID_VALUE = Pattern.compile("[a-z][a-z0-9_-]{0,31}");

    public static final SourceId NHENTAI = new SourceId("nhentai");
    public static final SourceId JMCOMIC = new SourceId("jmcomic");

    private final String value;

    private SourceId(@NonNull String value) {
        this.value = value;
    }

    @NonNull
    public static SourceId of(@NonNull String value) {
        Objects.requireNonNull(value, "value");
        if (!VALID_VALUE.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid source identifier");
        }
        if (NHENTAI.value.equals(value)) return NHENTAI;
        if (JMCOMIC.value.equals(value)) return JMCOMIC;
        return new SourceId(value);
    }

    @NonNull
    public String value() {
        return value;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof SourceId && value.equals(((SourceId) other).value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @NonNull
    @Override
    public String toString() {
        return value;
    }
}
