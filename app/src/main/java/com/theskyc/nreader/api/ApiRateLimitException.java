// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api;

import java.io.IOException;

public final class ApiRateLimitException extends IOException {
    private final long retryAfterMillis;

    public ApiRateLimitException(long retryAfterMillis) {
        super("API request rate limited");
        this.retryAfterMillis = retryAfterMillis;
    }

    public ApiRateLimitException(String retryAfter) {
        this(ApiRateLimiter.parseRetryAfter(retryAfter, System.currentTimeMillis()));
    }

    public long getRetryAfterMillis() {
        return retryAfterMillis;
    }
}
