package com.theskyc.nreader.components.reader;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ReaderVisibleWaitTrackerTest {
    @Test public void countsOnlyCompletedVisibleTargets() {
        List<Long> samples = new ArrayList<>();
        ReaderVisibleWaitTracker tracker = new ReaderVisibleWaitTracker(samples::add);
        tracker.begin(100, true, false);
        tracker.update(101, true, false);
        tracker.begin(200, false, false);
        tracker.update(250, false, false);
        tracker.update(300, true, false);
        tracker.begin(400, false, false);
        tracker.cancel();
        tracker.update(450, true, false);
        tracker.begin(500, false, false);
        tracker.update(510, false, true);
        tracker.update(520, true, false);
        tracker.begin(600, false, false);
        tracker.begin(700, false, false);
        tracker.update(720, true, false);
        assertEquals(Arrays.asList(0L, 100L, 20L), samples);
    }
}
