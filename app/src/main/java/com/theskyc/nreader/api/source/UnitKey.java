// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.NonNull;

import java.util.Objects;

/** Portable identity of a reading unit belonging to a work. */
public final class UnitKey {
    private final WorkKey workKey;
    private final String nativeId;
    private final boolean defaultUnit;

    private UnitKey(@NonNull WorkKey workKey, String nativeId, boolean defaultUnit) {
        this.workKey = Objects.requireNonNull(workKey, "workKey");
        this.nativeId = nativeId;
        this.defaultUnit = defaultUnit;
    }

    @NonNull
    public static UnitKey defaultUnit(@NonNull WorkKey workKey) {
        return new UnitKey(workKey, null, true);
    }

    @NonNull
    public static UnitKey nativeUnit(@NonNull WorkKey workKey, @NonNull String nativeId) {
        return new UnitKey(workKey, WorkKey.requireNativeId(nativeId), false);
    }

    @NonNull
    public WorkKey workKey() {
        return workKey;
    }

    public boolean isDefaultUnit() {
        return defaultUnit;
    }

    @NonNull
    public String nativeId() {
        if (defaultUnit) throw new IllegalStateException("Default unit has no native identifier");
        return nativeId;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof UnitKey)) return false;
        UnitKey key = (UnitKey) other;
        return workKey.equals(key.workKey) && defaultUnit == key.defaultUnit
            && Objects.equals(nativeId, key.nativeId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(workKey, nativeId, defaultUnit);
    }
}
