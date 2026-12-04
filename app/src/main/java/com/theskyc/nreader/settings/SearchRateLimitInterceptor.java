// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import android.os.SystemClock;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.ApiRateLimiter;
import com.theskyc.nreader.api.ApiRateLimitException;
import com.theskyc.nreader.utility.Utility;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/** Applies the documented search quota after authentication has selected the credentials. */
public final class SearchRateLimitInterceptor implements Interceptor {
    private static final ApiRateLimiter LIMITER = new ApiRateLimiter(new ApiRateLimiter.Clock() {
        @Override public long elapsedMillis() { return SystemClock.elapsedRealtime(); }
        @Override public long wallMillis() { return System.currentTimeMillis(); }
    });

    private final ApiRateLimiter limiter;
    private final java.util.function.Predicate<Request> eligible;

    public SearchRateLimitInterceptor() {
        this(LIMITER);
    }

    SearchRateLimitInterceptor(ApiRateLimiter limiter) {
        this(limiter, SearchRateLimitInterceptor::isEligible);
    }

    SearchRateLimitInterceptor(ApiRateLimiter limiter, java.util.function.Predicate<Request> eligible) {
        this.limiter = limiter;
        this.eligible = eligible;
    }

    private static boolean isEligible(Request request) {
        return "GET".equals(request.method()) && "/api/v2/search".equals(request.url().encodedPath())
            && (ApiAuthInterceptor.isTrustedApiRequest(request.url(), Utility.ORIGINAL_URL)
                || ApiAuthInterceptor.isTrustedApiRequest(request.url(), Utility.getHost()));
    }

    @NonNull
    @Override public Response intercept(@NonNull Chain chain) throws IOException {
        Request request = chain.request();
        if (!eligible.test(request)) return chain.proceed(request);

        if (chain.call().isCanceled()) throw new IOException("API request canceled");
        int limit = request.header("Authorization") == null ? 10 : 20;
        List<ApiRateLimiter.Rule> rules = Collections.singletonList(
            new ApiRateLimiter.Rule("search-ip", limit, 60000));
        long wait = limiter.tryAcquire(rules);
        if (wait > 0) throw new ApiRateLimitException(wait);
        Response response = chain.proceed(request);
        if (response.code() == 429) {
            long retryAfter = limiter.onRateLimited(rules, response.header("Retry-After"));
            response.close();
            throw new ApiRateLimitException(retryAfter);
        }
        return response;
    }
}
