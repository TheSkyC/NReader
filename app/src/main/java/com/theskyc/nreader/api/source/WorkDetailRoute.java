// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/** Versioned, provider-neutral input for the host-owned work-detail route. */
public final class WorkDetailRoute {
    public static final int VERSION = 1;
    private static final String PREFIX = "com.theskyc.nreader.route.work_detail.";
    private static final String EXTRA_VERSION = PREFIX + "version";
    private static final String EXTRA_SOURCE_ID = PREFIX + "source_id";
    private static final String EXTRA_WORK_ID = PREFIX + "work_id";
    private static final String EXTRA_UNIT_KIND = PREFIX + "unit_kind";
    private static final String EXTRA_UNIT_ID = PREFIX + "unit_id";
    private static final String EXTRA_PAGE = PREFIX + "page";

    @NonNull private final WorkKey workKey;
    @Nullable private final UnitKey requestedUnit;
    @Nullable private final Integer requestedPage;

    public WorkDetailRoute(@NonNull WorkKey workKey, @Nullable UnitKey requestedUnit,
                           @Nullable Integer requestedPage) {
        this.workKey = Objects.requireNonNull(workKey, "workKey");
        if (requestedUnit != null && !workKey.equals(requestedUnit.workKey()))
            throw new IllegalArgumentException("Requested unit belongs to a different work");
        if (requestedPage != null && (requestedUnit == null || requestedPage < 1))
            throw new IllegalArgumentException("A requested page requires a unit and must be one-based");
        this.requestedUnit = requestedUnit;
        this.requestedPage = requestedPage;
    }

    @NonNull public WorkKey workKey() {
        return workKey;
    }

    @Nullable public UnitKey requestedUnit() {
        return requestedUnit;
    }

    @Nullable public Integer requestedPage() {
        return requestedPage;
    }

    /** Adds the route's scalar identity without removing legacy extras on the intent. */
    @NonNull public Intent writeTo(@NonNull Intent intent) {
        Objects.requireNonNull(intent, "intent");
        intent.putExtra(EXTRA_VERSION, VERSION);
        intent.putExtra(EXTRA_SOURCE_ID, workKey.sourceId().value());
        intent.putExtra(EXTRA_WORK_ID, workKey.nativeId());
        if (requestedUnit == null) {
            intent.removeExtra(EXTRA_UNIT_KIND);
            intent.removeExtra(EXTRA_UNIT_ID);
            intent.removeExtra(EXTRA_PAGE);
        } else {
            intent.putExtra(EXTRA_UNIT_KIND, requestedUnit.isDefaultUnit() ? "default" : "native");
            if (requestedUnit.isDefaultUnit()) intent.removeExtra(EXTRA_UNIT_ID);
            else intent.putExtra(EXTRA_UNIT_ID, requestedUnit.nativeId());
            if (requestedPage == null) intent.removeExtra(EXTRA_PAGE);
            else intent.putExtra(EXTRA_PAGE, requestedPage);
        }
        return intent;
    }

    /** Returns null when the intent has no valid route from this codec version. */
    @Nullable public static WorkDetailRoute readFrom(@NonNull Intent intent) {
        Objects.requireNonNull(intent, "intent");
        if (!intent.hasExtra(EXTRA_VERSION)) return null;
        try {
            if (intent.getIntExtra(EXTRA_VERSION, -1) != VERSION) return null;
            WorkKey workKey = new WorkKey(SourceId.of(intent.getStringExtra(EXTRA_SOURCE_ID)),
                intent.getStringExtra(EXTRA_WORK_ID));
            String unitKind = intent.getStringExtra(EXTRA_UNIT_KIND);
            UnitKey unit = null;
            if (unitKind != null) {
                if ("default".equals(unitKind)) {
                    if (intent.hasExtra(EXTRA_UNIT_ID)) return null;
                    unit = UnitKey.defaultUnit(workKey);
                } else if ("native".equals(unitKind)) {
                    unit = UnitKey.nativeUnit(workKey, intent.getStringExtra(EXTRA_UNIT_ID));
                } else return null;
            }
            Integer page = intent.hasExtra(EXTRA_PAGE) ? intent.getIntExtra(EXTRA_PAGE, -1) : null;
            return new WorkDetailRoute(workKey, unit, page);
        } catch (RuntimeException invalidRoute) {
            return null;
        }
    }
}
