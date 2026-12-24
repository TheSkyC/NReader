// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import androidx.annotation.Nullable;

import com.bumptech.glide.load.DataSource;
import com.theskyc.nreader.R;

public enum ReaderCacheOrigin {
    MEMORY(R.string.reader_cache_status_memory),
    DISK(R.string.reader_cache_status_disk);

    private final int descriptionResource;

    ReaderCacheOrigin(int descriptionResource) {
        this.descriptionResource = descriptionResource;
    }

    @Nullable
    public static ReaderCacheOrigin from(@Nullable DataSource source) {
        if (source == DataSource.MEMORY_CACHE) return MEMORY;
        if (source == DataSource.DATA_DISK_CACHE || source == DataSource.RESOURCE_DISK_CACHE) return DISK;
        return null;
    }

    public int descriptionResource() {
        return descriptionResource;
    }
}
