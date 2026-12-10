// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.NonNull;

import java.util.Objects;

/** Portable identity of one work within one source. */
public final class WorkKey {
    private static final int MAX_NATIVE_ID_LENGTH = 256;

    private final SourceId sourceId;
    private final String nativeId;

    public WorkKey(@NonNull SourceId sourceId, @NonNull String nativeId) {
        this.sourceId = Objects.requireNonNull(sourceId, "sourceId");
        this.nativeId = requireNativeId(nativeId);
    }

    @NonNull
    public SourceId sourceId() {
        return sourceId;
    }

    @NonNull
    public String nativeId() {
        return nativeId;
    }

    static String requireNativeId(String value) {
        Objects.requireNonNull(value, "nativeId");
        if (value.isEmpty() || value.length() > MAX_NATIVE_ID_LENGTH) {
            throw new IllegalArgumentException("Invalid native identity length");
        }
        for (int index = 0; index < value.length(); index++) {
            if (Character.isISOControl(value.charAt(index))) {
                throw new IllegalArgumentException("Native identity contains a control character");
            }
        }
        return value;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof WorkKey)) return false;
        WorkKey key = (WorkKey) other;
        return sourceId.equals(key.sourceId) && nativeId.equals(key.nativeId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sourceId, nativeId);
    }
}
