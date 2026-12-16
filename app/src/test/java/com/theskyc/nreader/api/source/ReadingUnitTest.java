package com.theskyc.nreader.api.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class ReadingUnitTest {
    @Test
    public void acceptsLongDisplayTitlesWithinPresentationBound() {
        String title = new String(new char[512]).replace('\0', 'x');
        ReadingUnit unit = new ReadingUnit(UnitKey.nativeUnit(
            new WorkKey(SourceId.JMCOMIC, "123"), "456"), title,
            0L, UnitAccess.UNKNOWN, null);

        assertEquals(title, unit.title());
    }

    @Test
    public void rejectsEmptyOrControlCharacterTitles() {
        UnitKey key = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "123"), "456");

        assertThrows(IllegalArgumentException.class,
            () -> new ReadingUnit(key, " ", 0L, UnitAccess.UNKNOWN, null));
        assertThrows(IllegalArgumentException.class,
            () -> new ReadingUnit(key, "chapter\nname", 0L, UnitAccess.UNKNOWN, null));
    }
}
