// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import android.os.CancellationSignal;

import com.theskyc.nreader.api.source.PageReference;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class ReaderSessionTest {
    @Test
    public void resolvesOneBasedManifestPageFromZeroBasedReaderPosition() throws Exception {
        UnitKey unitKey = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "work-1"), "chapter-2");
        SourcePageManifest manifest = new SourcePageManifest(unitKey, SourcePageManifest.Coverage.COMPLETE,
            Arrays.asList(new PageReference(1, "001.jpg"), new PageReference(2, "002.jpg")));
        File expectedFile = new File("page.jpg");
        PageReference[] acquiredPage = new PageReference[1];
        CancellationSignal[] receivedSignal = new CancellationSignal[1];
        ReaderSession session = new ReaderSession(unitKey, "Chapter 2", manifest, (page, signal) -> {
            acquiredPage[0] = page;
            receivedSignal[0] = signal;
            return expectedFile;
        });
        CancellationSignal signal = new CancellationSignal();

        assertEquals(2, session.pageCount());
        assertEquals("Chapter 2", session.title());
        assertSame(expectedFile, session.acquirePage(1, signal));
        assertEquals(new PageReference(2, "002.jpg"), acquiredPage[0]);
        assertSame(signal, receivedSignal[0]);
    }

    @Test
    public void rejectsManifestForDifferentUnitAndOutOfRangePositions() {
        UnitKey unitKey = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "work-1"), "chapter-2");
        UnitKey otherUnit = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "work-1"), "chapter-3");
        SourcePageManifest manifest = new SourcePageManifest(unitKey, SourcePageManifest.Coverage.COMPLETE,
            Arrays.asList(new PageReference(1, "001.jpg")));

        assertThrows(IllegalArgumentException.class,
            () -> new ReaderSession(otherUnit, "Chapter 3", manifest, (page, signal) -> new File("unused")));
        ReaderSession session = new ReaderSession(unitKey, "Chapter 2", manifest,
            (page, signal) -> new File("unused"));
        assertThrows(IndexOutOfBoundsException.class, () -> session.pageAt(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> session.pageAt(1));
    }
}
