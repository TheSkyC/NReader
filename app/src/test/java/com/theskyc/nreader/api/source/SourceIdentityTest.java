// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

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
        SourceRegistry registry = SourceRegistry.bundled(nhentai, jmcomic);

        assertSame(nhentai, registry.find(SourceId.NHENTAI));
        assertEquals(Arrays.asList(nhentai, jmcomic), registry.all());
        assertFalse(registry.find(SourceId.JMCOMIC).isAvailable());
        assertThrows(IllegalArgumentException.class,
            () -> new SourceRegistry(Arrays.asList(nhentai, new SourceDescriptor(SourceId.NHENTAI, 3, true))));
        assertThrows(UnsupportedOperationException.class, () -> registry.all().clear());
    }

    private static String repeat(char value, int count) {
        char[] values = new char[count];
        Arrays.fill(values, value);
        return new String(values);
    }
}
