// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class JmBandPlanTest {
    @Test
    public void calculatesLegacyAndDynamicScrambleCounts() {
        assertEquals(0, JmBandPlan.count(220980, 220979, "page.jpg"));
        assertEquals(10, JmBandPlan.count(220980, 220980, "page.jpg"));
        assertEquals(10, JmBandPlan.count(220980, 268849, "page.jpg"));
        assertEquals(4, JmBandPlan.count(220980, 268850, "page.jpg"));
        assertEquals(10, JmBandPlan.count(220980, 421926, "page.jpg"));
        assertEquals(6, JmBandPlan.count(220980, 438516, "00001.jpg"));
        assertEquals(JmBandPlan.count(220980, 438516, "00001.png"),
            JmBandPlan.count(220980, 438516, "00001.jpg"));
    }

    @Test
    public void dividesRowsFromBottomAndAccountsForRemainder() {
        List<JmBandPlan.Band> bands = JmBandPlan.rows(11, 4);

        assertEquals(4, bands.size());
        assertEquals(6, bands.get(0).sourceStart);
        assertEquals(0, bands.get(0).destinationStart);
        assertEquals(5, bands.get(0).height);
        assertEquals(0, bands.get(3).sourceStart);
        assertEquals(9, bands.get(3).destinationStart);
        assertEquals(2, bands.get(3).height);
        assertThrows(IllegalArgumentException.class, () -> JmBandPlan.rows(10, 0));
    }
}
