package com.theskyc.nreader.components.reader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.bumptech.glide.load.DataSource;

import org.junit.Test;

public class ReaderCacheOriginTest {
    @Test
    public void identifiesMemoryAndDiskCacheHits() {
        assertEquals(ReaderCacheOrigin.MEMORY, ReaderCacheOrigin.from(DataSource.MEMORY_CACHE));
        assertEquals(ReaderCacheOrigin.DISK, ReaderCacheOrigin.from(DataSource.DATA_DISK_CACHE));
        assertEquals(ReaderCacheOrigin.DISK, ReaderCacheOrigin.from(DataSource.RESOURCE_DISK_CACHE));
    }

    @Test
    public void doesNotMarkNetworkOrLocalFilesAsCacheHits() {
        assertNull(ReaderCacheOrigin.from(DataSource.REMOTE));
        assertNull(ReaderCacheOrigin.from(DataSource.LOCAL));
        assertNull(ReaderCacheOrigin.from(null));
    }
}
