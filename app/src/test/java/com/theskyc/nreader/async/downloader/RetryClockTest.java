// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import org.junit.Test;

import static org.junit.Assert.*;

public class RetryClockTest {
    @Test
    public void sameBootKeepsOriginalMonotonicDeadlineAcrossProcessRestarts() {
        RetryClock.Recovery recovered = RetryClock.recover(60000, 1000, 61000, 7, "install-a",
            15000, 7, "install-a");
        assertNotNull(recovered);
        assertEquals(61000, recovered.deadline);
        assertFalse(recovered.rebased);
        RetryClock.Recovery afterDeadline = RetryClock.recover(60000, recovered.startedAt,
            recovered.deadline, 7, "install-a", 70000, 7, "install-a");
        assertNotNull(afterDeadline);
        assertEquals(61000, afterDeadline.deadline);
    }

    @Test
    public void rebootOrDifferentInstallationRestartsFullWaitOnce() {
        RetryClock.Recovery reboot = RetryClock.recover(60000, 1000, 61000, 7, "install-a",
            200, 8, "install-a");
        assertNotNull(reboot);
        assertTrue(reboot.rebased);
        assertEquals(60200, reboot.deadline);
        RetryClock.Recovery nextProcess = RetryClock.recover(60000, reboot.startedAt, reboot.deadline,
            8, "install-a", 500, 8, "install-a");
        assertNotNull(nextProcess);
        assertFalse(nextProcess.rebased);
        assertEquals(60200, nextProcess.deadline);
        RetryClock.Recovery restoredBackup = RetryClock.recover(60000, 1000, 61000, 7, "install-a",
            500, 7, "install-b");
        assertNotNull(restoredBackup);
        assertTrue(restoredBackup.rebased);
        assertEquals(60500, restoredBackup.deadline);
    }

    @Test
    public void rejectsUnverifiableOrUnrepresentableClockData() {
        assertNull(RetryClock.recover(60000, 1000, 61000, 7, "install-a", 500, 7, "install-a"));
        assertNull(RetryClock.recover(60000, 1000, 61000, 7, "install-a", 15000, -1, "install-a"));
        assertNull(RetryClock.recover(60000, 1000, 61000, 7, "install-a", 15000, 7, null));
        assertNull(RetryClock.recover(60000, 1000, 61001, 7, "install-a", 15000, 7, "install-a"));
        assertNull(RetryClock.recover(60000, 1000, 61000, 7, "install-a", Long.MAX_VALUE - 1, 8, "install-a"));
    }
}
