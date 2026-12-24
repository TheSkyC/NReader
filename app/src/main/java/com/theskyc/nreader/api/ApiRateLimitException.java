// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api;

import java.io.IOException;

public final class ApiRateLimitException extends IOException {
    private final long retryAfterMillis;
    private final boolean local;

    public ApiRateLimitException(long retryAfterMillis) {
        this(retryAfterMillis, false);
    }

    public ApiRateLimitException(long retryAfterMillis, boolean local) {
        super("API request rate limited");
        this.retryAfterMillis = retryAfterMillis;
        this.local = local;
    }

    public ApiRateLimitException(String retryAfter) {
        this(ApiRateLimiter.parseRetryAfter(retryAfter, System.currentTimeMillis()));
    }

    public long getRetryAfterMillis() {
        return retryAfterMillis;
    }

    public boolean isLocal() {
        return local;
    }
}
