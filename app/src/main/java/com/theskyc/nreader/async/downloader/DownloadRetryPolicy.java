// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import com.theskyc.nreader.api.ApiRateLimiter;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.LongUnaryOperator;

public final class DownloadRetryPolicy {
    public static final int MAX_ATTEMPTS = 4;
    public static final long MAX_DELAY_MILLIS = 30000;
    public static final long MAX_AUTOMATIC_WAIT_MILLIS = TimeUnit.DAYS.toMillis(1);

    private DownloadRetryPolicy() {}

    public static long delayMillis(int failedAttempts, String retryAfter, long now) {
        return delayMillis(failedAttempts, retryAfter, now,
            bound -> ThreadLocalRandom.current().nextLong(bound));
    }

    static long delayMillis(int failedAttempts, String retryAfter, long now, LongUnaryOperator randomBelow) {
        long delay = Math.min(MAX_DELAY_MILLIS, 1000L << Math.min(5, Math.max(0, failedAttempts - 1)));
        long jitterBound = Math.min(delay / 4, MAX_DELAY_MILLIS - delay);
        long jitter = randomBelow.applyAsLong(jitterBound + 1);
        long serverDelay = retryAfter == null ? 0 : ApiRateLimiter.parseRetryAfter(retryAfter, now);
        long minimum = Math.max(delay, serverDelay);
        return jitter > Long.MAX_VALUE - minimum ? Long.MAX_VALUE : minimum + jitter;
    }
}
