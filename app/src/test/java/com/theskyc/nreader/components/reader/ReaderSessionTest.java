// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import android.os.CancellationSignal;
import android.net.Uri;

import com.theskyc.nreader.api.source.PageReference;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class ReaderSessionTest {
    @Test
    public void resolvesOneBasedManifestPageFromZeroBasedReaderPosition() throws Exception {
        UnitKey unitKey = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "work-1"), "chapter-2");
        SourcePageManifest manifest = new SourcePageManifest(unitKey, SourcePageManifest.Coverage.COMPLETE,
            Arrays.asList(new PageReference(1, "001.jpg"), new PageReference(2, "002.jpg")));
        Uri expectedUri = Uri.parse("https://pages.example/page.jpg");
        PageReference[] acquiredPage = new PageReference[1];
        CancellationSignal[] receivedSignal = new CancellationSignal[1];
        ReaderSession session = new ReaderSession(unitKey, "Chapter 2", manifest, (page, signal) -> {
            acquiredPage[0] = page;
            receivedSignal[0] = signal;
            return ReaderPage.remote(expectedUri);
        });
        CancellationSignal signal = new CancellationSignal();

        assertEquals(2, session.pageCount());
        assertEquals("Chapter 2", session.title());
        assertSame(expectedUri, session.acquirePage(1, signal).remoteUri());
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
            () -> new ReaderSession(otherUnit, "Chapter 3", manifest,
                (page, signal) -> ReaderPage.remote(Uri.parse("https://pages.example/unused"))));
        ReaderSession session = new ReaderSession(unitKey, "Chapter 2", manifest,
            (page, signal) -> ReaderPage.remote(Uri.parse("https://pages.example/unused")));
        assertThrows(IndexOutOfBoundsException.class, () -> session.pageAt(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> session.pageAt(1));
    }
}
