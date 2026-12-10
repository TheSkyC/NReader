// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.NonNull;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** One validated observation of a work's units and the completeness of that observation. */
public final class DirectorySnapshot {
    public enum Coverage {
        UNKNOWN,
        PARTIAL,
        COMPLETE
    }

    public enum WorkShape {
        UNKNOWN,
        STANDALONE,
        SERIALIZED
    }

    private final WorkKey workKey;
    private final Coverage coverage;
    private final WorkShape workShape;
    private final List<ReadingUnit> units;

    public DirectorySnapshot(@NonNull WorkKey workKey, @NonNull Coverage coverage,
                             @NonNull WorkShape workShape, @NonNull List<ReadingUnit> units) {
        this.workKey = Objects.requireNonNull(workKey, "workKey");
        this.coverage = Objects.requireNonNull(coverage, "coverage");
        this.workShape = Objects.requireNonNull(workShape, "workShape");
        Objects.requireNonNull(units, "units");
        List<ReadingUnit> copy = new ArrayList<>(units.size());
        Set<UnitKey> keys = new HashSet<>();
        for (ReadingUnit unit : units) {
            Objects.requireNonNull(unit, "unit");
            if (!workKey.equals(unit.key().workKey())) {
                throw new IllegalArgumentException("Directory contains a unit from another work");
            }
            if (!keys.add(unit.key())) throw new IllegalArgumentException("Directory contains a duplicate unit");
            if (workShape == WorkShape.SERIALIZED && unit.key().isDefaultUnit()) {
                throw new IllegalArgumentException("Serialized work must use native unit identities");
            }
            copy.add(unit);
        }
        if (workShape == WorkShape.STANDALONE && copy.size() != 1) {
            throw new IllegalArgumentException("Standalone work must contain exactly one reading unit");
        }
        this.units = Collections.unmodifiableList(copy);
    }

    @NonNull
    public WorkKey workKey() {
        return workKey;
    }

    @NonNull
    public Coverage coverage() {
        return coverage;
    }

    @NonNull
    public WorkShape workShape() {
        return workShape;
    }

    @NonNull
    public List<ReadingUnit> units() {
        return units;
    }
}
