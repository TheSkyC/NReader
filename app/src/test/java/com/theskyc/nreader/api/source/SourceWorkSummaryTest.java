package com.theskyc.nreader.api.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class SourceWorkSummaryTest {
    @Test
    public void acceptsLongDisplayTitlesWithinPresentationBound() {
        String title = new String(new char[512]).replace('\0', 'x');
        SourceWorkSummary summary = new SourceWorkSummary(
            new WorkKey(SourceId.JMCOMIC, "123"), title, "author", null);

        assertEquals(title, summary.title());
    }

    @Test
    public void rejectsEmptyOrControlCharacterTitles() {
        WorkKey key = new WorkKey(SourceId.NHENTAI, "123");

        assertThrows(IllegalArgumentException.class,
            () -> new SourceWorkSummary(key, " ", null, null));
        assertThrows(IllegalArgumentException.class,
            () -> new SourceWorkSummary(key, "title\nwith control", null, null));
    }
}
