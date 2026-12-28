package com.theskyc.nreader.components.reader;

import org.junit.Test;

import static com.theskyc.nreader.components.reader.ReaderTapZones.Action.CONTROLS;
import static com.theskyc.nreader.components.reader.ReaderTapZones.Action.NEXT;
import static com.theskyc.nreader.components.reader.ReaderTapZones.Action.NONE;
import static com.theskyc.nreader.components.reader.ReaderTapZones.Action.PREVIOUS;
import static com.theskyc.nreader.components.reader.ReaderTapZones.READER_TAP_CONTROLS;
import static com.theskyc.nreader.components.reader.ReaderTapZones.READER_TAP_EDGE;
import static com.theskyc.nreader.components.reader.ReaderTapZones.READER_TAP_NONE;
import static org.junit.Assert.assertEquals;

public class ReaderTapZonesTest {
    @Test
    public void edgeBoundariesBelongToCenterAndFollowReadingDirection() {
        var regions = ReaderTapZones.regions(READER_TAP_EDGE, true, false, true);
        float leftBoundary = regions.get(0).end;
        float rightBoundary = regions.get(2).start;
        assertEquals(NEXT, ReaderTapZones.actionAt(READER_TAP_EDGE, true, false, true, Math.nextDown(leftBoundary)));
        assertEquals(CONTROLS, ReaderTapZones.actionAt(READER_TAP_EDGE, true, false, true, leftBoundary));
        assertEquals(CONTROLS, ReaderTapZones.actionAt(READER_TAP_EDGE, true, false, true, rightBoundary));
        assertEquals(PREVIOUS, ReaderTapZones.actionAt(READER_TAP_EDGE, true, false, true, Math.nextUp(rightBoundary)));
        assertEquals(PREVIOUS, ReaderTapZones.actionAt(READER_TAP_EDGE, true, false, false, 0f));
        assertEquals(NEXT, ReaderTapZones.actionAt(READER_TAP_EDGE, true, false, false, 1f));
    }

    @Test
    public void disabledTappingCanStillRevealHiddenControlsInTheCenter() {
        assertEquals(NONE, ReaderTapZones.actionAt(READER_TAP_NONE, true, false, false, 0f));
        assertEquals(CONTROLS, ReaderTapZones.actionAt(READER_TAP_NONE, true, false, false, .5f));
        assertEquals(NONE, ReaderTapZones.actionAt(READER_TAP_NONE, false, false, false, .5f));
    }

    @Test
    public void controlsModeAndAutoScrollUseOneFullWidthRegion() {
        assertEquals(1, ReaderTapZones.regions(READER_TAP_CONTROLS, false, false, false).size());
        assertEquals(CONTROLS, ReaderTapZones.actionAt(READER_TAP_CONTROLS, true, false, false, 1f));
        assertEquals(CONTROLS, ReaderTapZones.actionAt(READER_TAP_EDGE, true, true, true, 0f));
    }
}
