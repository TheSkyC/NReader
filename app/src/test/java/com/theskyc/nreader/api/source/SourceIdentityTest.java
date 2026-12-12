// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

import com.theskyc.nreader.R;
import com.theskyc.nreader.components.BundledSources;

import org.junit.Test;

import java.util.Arrays;

public class SourceIdentityTest {
    @Test
    public void workIdentityIncludesSourceAndPreservesNativeId() {
        WorkKey jm = new WorkKey(SourceId.JMCOMIC, "000123");
        assertEquals("000123", jm.nativeId());
        assertEquals(jm, new WorkKey(SourceId.of("jmcomic"), "000123"));
        assertNotEquals(jm, new WorkKey(SourceId.NHENTAI, "000123"));
    }

    @Test
    public void legacyNhentaiGalleryIdsMapToDefaultUnits() {
        WorkKey work = LegacyNhentaiIdentity.workKey(42);
        UnitKey unit = LegacyNhentaiIdentity.unitKey(42);

        assertEquals(SourceId.NHENTAI, work.sourceId());
        assertEquals("42", work.nativeId());
        assertEquals(work, unit.workKey());
        assertTrue(unit.isDefaultUnit());
        assertNull(LegacyNhentaiIdentity.workKey(0));
        assertNull(LegacyNhentaiIdentity.unitKey(-1));
    }

    @Test
    public void unitIdentitySeparatesDefaultFromNativeText() {
        WorkKey work = new WorkKey(SourceId.JMCOMIC, "series-1");
        UnitKey defaultUnit = UnitKey.defaultUnit(work);
        UnitKey nativeUnit = UnitKey.nativeUnit(work, "default");

        assertTrue(defaultUnit.isDefaultUnit());
        assertFalse(nativeUnit.isDefaultUnit());
        assertNotEquals(defaultUnit, nativeUnit);
        assertEquals("default", nativeUnit.nativeId());
        assertThrows(IllegalStateException.class, defaultUnit::nativeId);
    }

    @Test
    public void rejectsMalformedOrUnboundedIdentities() {
        assertThrows(IllegalArgumentException.class, () -> SourceId.of("JMComic"));
        assertThrows(IllegalArgumentException.class, () -> new WorkKey(SourceId.JMCOMIC, ""));
        assertThrows(IllegalArgumentException.class, () -> new WorkKey(SourceId.JMCOMIC, "a\nb"));
        assertThrows(IllegalArgumentException.class, () -> new WorkKey(SourceId.JMCOMIC, repeat('x', 257)));
    }

    @Test
    public void registryPreservesOrderAndRejectsDuplicateIds() {
        SourceDescriptor nhentai = new SourceDescriptor(SourceId.NHENTAI, 1, true);
        SourceDescriptor jmcomic = new SourceDescriptor(SourceId.JMCOMIC, 2, false);
        SourceDescriptor thirdSource = new SourceDescriptor(SourceId.of("thirdsource"), 3, true);
        SourceRegistry registry = new SourceRegistry(Arrays.asList(nhentai, jmcomic, thirdSource));

        assertSame(nhentai, registry.find(SourceId.NHENTAI));
        assertEquals(Arrays.asList(nhentai, jmcomic, thirdSource), registry.all());
        assertSame(thirdSource, registry.find(SourceId.of("thirdsource")));
        assertFalse(registry.find(SourceId.JMCOMIC).isAvailable());
        assertThrows(IllegalArgumentException.class,
            () -> new SourceRegistry(Arrays.asList(nhentai, new SourceDescriptor(SourceId.NHENTAI, 3, true))));
        assertThrows(UnsupportedOperationException.class, () -> registry.all().clear());
    }

    @Test
    public void bundledSourceMetadataUsesStableIdsAndDisplayNames() {
        SourceRegistry registry = BundledSources.registry();

        assertSame(registry, BundledSources.registry());
        assertEquals(2, registry.all().size());
        assertEquals(R.string.source_nhentai, registry.find(SourceId.NHENTAI).displayNameResource());
        assertEquals(R.string.source_jmcomic, registry.find(SourceId.JMCOMIC).displayNameResource());
        assertTrue(registry.find(SourceId.NHENTAI).isAvailable());
        assertTrue(registry.find(SourceId.JMCOMIC).isAvailable());
    }

    @Test
    public void directoryRequiresEvidenceForStandaloneAndSerializedShapes() {
        WorkKey work = new WorkKey(SourceId.JMCOMIC, "series-7");
        ReadingUnit chapter = new ReadingUnit(UnitKey.nativeUnit(work, "0008"), "第 8 话", 8,
            UnitAccess.AVAILABLE, 24L);

        DirectorySnapshot partialSeries = new DirectorySnapshot(work, DirectorySnapshot.Coverage.PARTIAL,
            DirectorySnapshot.WorkShape.SERIALIZED, Arrays.asList(chapter));
        assertEquals("0008", partialSeries.units().get(0).key().nativeId());
        assertEquals(Long.valueOf(24), partialSeries.units().get(0).pageCount());
        assertThrows(UnsupportedOperationException.class, () -> partialSeries.units().clear());
        DirectorySnapshot emptySeries = new DirectorySnapshot(work, DirectorySnapshot.Coverage.COMPLETE,
            DirectorySnapshot.WorkShape.SERIALIZED, java.util.Collections.emptyList());
        assertTrue(emptySeries.units().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new DirectorySnapshot(work,
            DirectorySnapshot.Coverage.COMPLETE, DirectorySnapshot.WorkShape.STANDALONE,
            java.util.Collections.emptyList()));
        assertThrows(IllegalArgumentException.class, () -> new ReadingUnit(chapter.key(), "chapter", 8,
            UnitAccess.AVAILABLE, -1L));
    }

    private static String repeat(char value, int count) {
        char[] values = new char[count];
        Arrays.fill(values, value);
        return new String(values);
    }
}
