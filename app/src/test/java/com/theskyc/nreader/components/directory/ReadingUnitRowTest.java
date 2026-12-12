// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.directory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;

import org.junit.Test;

public class ReadingUnitRowTest {
    @Test
    public void keepsQualifiedUnitAndOptionalDisplayState() {
        UnitKey unit = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "series-1"), "chapter-2");

        ReadingUnitRow row = new ReadingUnitRow(unit, " Chapter 2 ", " Page 4 of 12 ", " ",
            ReadingUnitRow.DownloadAction.COMPLETE, null);

        assertEquals(unit, row.key());
        assertEquals("Chapter 2", row.title());
        assertEquals("Page 4 of 12", row.progress());
        assertNull(row.downloadState());
        assertEquals(ReadingUnitRow.DownloadAction.COMPLETE, row.downloadAction());
    }

    @Test
    public void availableDownloadRequiresAnAccessibleLabel() {
        UnitKey unit = UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI, "42"));

        assertThrows(IllegalArgumentException.class, () -> new ReadingUnitRow(unit, "Gallery", null, null,
            ReadingUnitRow.DownloadAction.DOWNLOAD, null));
    }
}
