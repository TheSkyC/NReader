// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import androidx.annotation.Nullable;

/** Maps the existing positive nhentai database ID to the portable identity contract. */
public final class LegacyNhentaiIdentity {
    private LegacyNhentaiIdentity() { }

    @Nullable
    public static WorkKey workKey(int galleryId) {
        if (galleryId <= 0) return null;
        return new WorkKey(SourceId.NHENTAI, Integer.toString(galleryId));
    }

    @Nullable
    public static UnitKey unitKey(int galleryId) {
        WorkKey workKey = workKey(galleryId);
        return workKey == null ? null : UnitKey.defaultUnit(workKey);
    }
}
