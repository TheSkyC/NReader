// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import com.theskyc.nreader.api.ApiRateLimiter;

public final class DownloadRetryPolicy {
    public static final int MAX_ATTEMPTS = 4;
    public static final long MAX_DELAY_MILLIS = 30000;

    private DownloadRetryPolicy() {}

    public static long delayMillis(int failedAttempts, String retryAfter, long now) {
        long delay = Math.min(MAX_DELAY_MILLIS, 1000L << Math.min(5, Math.max(0, failedAttempts - 1)));
        if (retryAfter == null) return delay;
        long serverDelay = ApiRateLimiter.parseRetryAfter(retryAfter, now);
        if (serverDelay > MAX_DELAY_MILLIS) return -1;
        return Math.max(delay, serverDelay);
    }
}
