// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import org.junit.Test;

import static org.junit.Assert.*;

public class DownloadRetryPolicyTest {
    @Test
    public void classifiesPermanentAndTransientFailures() {
        assertEquals(DownloadFailure.AUTHENTICATION, DownloadFailure.fromHttpCode(403));
        assertFalse(DownloadFailure.fromHttpCode(401).retryable);
        assertEquals(DownloadFailure.NOT_FOUND, DownloadFailure.fromHttpCode(404));
        assertFalse(DownloadFailure.STORAGE.retryable);
        assertTrue(DownloadFailure.fromHttpCode(429).retryable);
        assertTrue(DownloadFailure.fromHttpCode(503).retryable);
    }

    @Test
    public void backoffIsExponentialAndBounded() {
        assertEquals(1000, DownloadRetryPolicy.delayMillis(1, null, 0, bound -> 0));
        assertEquals(1250, DownloadRetryPolicy.delayMillis(1, null, 0, bound -> bound - 1));
        assertEquals(2500, DownloadRetryPolicy.delayMillis(2, null, 0, bound -> bound - 1));
        assertEquals(5000, DownloadRetryPolicy.delayMillis(3, null, 0, bound -> bound - 1));
        assertEquals(30000, DownloadRetryPolicy.delayMillis(100, null, 0, bound -> bound - 1));
        assertEquals(4, DownloadRetryPolicy.MAX_ATTEMPTS);
    }

    @Test
    public void handlesSecondsDatesAndMalformedRetryHints() {
        assertEquals(10000, DownloadRetryPolicy.delayMillis(1, "10", 0, bound -> 0));
        assertEquals(10250, DownloadRetryPolicy.delayMillis(1, "10", 0, bound -> bound - 1));
        assertEquals(1250, DownloadRetryPolicy.delayMillis(1, "nonsense", 0, bound -> bound - 1));
        assertEquals(1250, DownloadRetryPolicy.delayMillis(1, "-5", 0, bound -> bound - 1));
        assertEquals(Long.MAX_VALUE, DownloadRetryPolicy.delayMillis(1, "99999999999999999999999", 0, bound -> bound - 1));
        assertEquals(10250, DownloadRetryPolicy.delayMillis(1, "Thu, 1 Jan 1970 00:00:10 GMT", 0, bound -> bound - 1));
        assertTrue(DownloadRetryPolicy.delayMillis(1, "Fri, 31 Dec 9999 23:59:59 GMT", 0) > 30000);
        assertEquals(1250, DownloadRetryPolicy.delayMillis(1, "1.5", 0, bound -> bound - 1));
        assertEquals(1250, DownloadRetryPolicy.delayMillis(1, "1e3", 0, bound -> bound - 1));
    }
}
