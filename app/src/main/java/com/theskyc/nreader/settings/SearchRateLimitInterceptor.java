// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import android.os.SystemClock;
import android.content.Context;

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

/** Applies reviewed API quotas after authentication has selected the credentials. */
public final class SearchRateLimitInterceptor implements Interceptor {
    private static final class LimiterHolder {
        static final ApiRateLimiter LIMITER = new ApiRateLimiter(new ApiRateLimiter.Clock() {
            @Override public long elapsedMillis() { return SystemClock.elapsedRealtime(); }
            @Override public long wallMillis() { return System.currentTimeMillis(); }
        }, true);
    }

    private final ApiRateLimiter limiter;
    private final java.util.function.Predicate<Request> eligible;
    private final PolicyProvider policyProvider;

    interface PolicyProvider {
        SearchRatePolicy get() throws IOException;
    }

    public SearchRateLimitInterceptor(Context context) {
        this(LimiterHolder.LIMITER, SearchRateLimitInterceptor::isEligible, new PolicyProvider() {
            private SearchRatePolicy policy;

            @Override public synchronized SearchRatePolicy get() throws IOException {
                if (policy == null) {
                    try (java.io.InputStream input = context.getApplicationContext()
                        .getAssets().open(SearchRatePolicy.ASSET)) {
                        policy = SearchRatePolicy.read(input);
                    }
                }
                return policy;
            }
        });
    }

    SearchRateLimitInterceptor(ApiRateLimiter limiter, java.util.function.Predicate<Request> eligible,
                               PolicyProvider policyProvider) {
        this.limiter = limiter;
        this.eligible = eligible;
        this.policyProvider = policyProvider;
    }

    private static boolean isEligible(Request request) {
        return ApiAuthInterceptor.isTrustedApiRequest(request.url(), Utility.ORIGINAL_URL)
            || ApiAuthInterceptor.isTrustedApiRequest(request.url(), Utility.getHost());
    }

    private static String operation(Request request) {
        String path = request.url().encodedPath();
        if ("GET".equals(request.method()) && "/api/v2/captcha".equals(path)) return "auth-captcha";
        if ("GET".equals(request.method()) && "/api/v2/pow".equals(path)) return "auth-pow";
        if ("POST".equals(request.method()) && "/api/v2/auth/login".equals(path)) return "auth-login";
        if ("POST".equals(request.method()) && "/api/v2/auth/refresh".equals(path))
            return "auth-refresh-mutation";
        if ("GET".equals(request.method()) && "/api/v2/user".equals(path)) return "account-user-profile";
        if (("POST".equals(request.method()) || "DELETE".equals(request.method()))
            && path.matches("/api/v2/galleries/[0-9]+/favorite")) return "account-favorite-mutation";
        if ("POST".equals(request.method()) && "/api/v2/blacklist".equals(path))
            return "account-blacklist-mutation";
        if ("POST".equals(request.method()) && path.matches("/api/v2/galleries/[0-9]+/comments"))
            return "account-comment-mutation";
        if ("DELETE".equals(request.method()) && path.matches("/api/v2/comments/[0-9]+"))
            return "account-comment-mutation";
        if ("POST".equals(request.method()) && path.matches("/api/v2/galleries/[0-9]+/download")) {
            List<String> formats = request.url().queryParameterValues("format");
            if (formats.isEmpty()) return "archive";
            if (formats.size() == 1
                && ("zip".equals(formats.get(0)) || "cbz".equals(formats.get(0)))) return "archive";
            return null;
        }
        if (!"GET".equals(request.method())) return null;
        if (path.matches("/api/v2/galleries/[0-9]+/favorite")) return "account-favorite-check";
        if ("/api/v2/favorites/random".equals(path)) return "account-favorites-random";
        if ("/api/v2/favorites".equals(path)) return "account-favorites";
        if ("/api/v2/blacklist/ids".equals(path)) return "account-blacklist-ids";
        if ("/api/v2/blacklist".equals(path)) return "account-blacklist";
        if ("/api/v2/search".equals(path)) return "search";
        if ("/api/v2/galleries".equals(path) || "/api/v2/galleries/tagged".equals(path)) return "list";
        if ("/api/v2/galleries/random".equals(path)) return "random";
        if (path.matches("/api/v2/galleries/[0-9]+/comments")) return "comments";
        if ("/api/v2/tags/ids".equals(path)) return "tag-ids";
        if (path.matches("/api/v2/galleries/[0-9]+")) return "detail";
        return null;
    }

    @NonNull
    @Override public Response intercept(@NonNull Chain chain) throws IOException {
        Request request = chain.request();
        if (!eligible.test(request)) return chain.proceed(request);
        String operation = operation(request);
        if (chain.call().isCanceled()) throw new IOException("API request canceled");
        SearchRatePolicy policy = policyProvider.get();
        if (operation == null) {
            return proceedServerAuthoritative(chain, request,
                policy.mutation429FallbackWindowMillis, "unclassified-api");
        }
        boolean anonymous = request.header("Authorization") == null;
        if (operation.startsWith("account-") && anonymous && !operation.endsWith("-mutation")) {
            SearchRatePolicy.OperationLimit accountLimit = policy.accountReadOperations.get(
                operation.substring("account-".length()));
            if (accountLimit == null) throw new IOException("Missing account API rate-limit policy");
            return proceedServerAuthoritative(chain, request, accountLimit.windowMillis, operation);
        }
        if ("archive".equals(operation)) {
            List<ApiRateLimiter.Rule> rules = java.util.Arrays.asList(
                new ApiRateLimiter.Rule("archive-ip", policy.archiveIpLimit, policy.archiveWindowMillis),
                new ApiRateLimiter.Rule("archive-user", policy.archiveUserLimit, policy.archiveWindowMillis),
                new ApiRateLimiter.Rule("archive-key-owner", policy.archiveKeyOwnerLimit,
                    policy.archiveWindowMillis));
            return proceedWithLimits(chain, request, rules, policy.archiveWindowMillis);
        }
        if (operation.startsWith("auth-")) {
            return proceedServerAuthoritative(chain, request,
                policy.mutation429FallbackWindowMillis, operation);
        }
        if (operation.endsWith("-mutation")) {
            return proceedServerAuthoritative(chain, request, policy.mutation429FallbackWindowMillis, operation);
        }
        if (operation.startsWith("account-")) {
            SearchRatePolicy.OperationLimit accountLimit = policy.accountReadOperations.get(
                operation.substring("account-".length()));
            if (accountLimit == null) throw new IOException("Missing account API rate-limit policy");
            return proceedServerAuthoritative(chain, request, accountLimit.windowMillis, operation);
        }
        int limit;
        long window;
        if ("search".equals(operation)) {
            limit = anonymous ? policy.anonymousLimit : policy.authenticatedLimit;
            window = policy.windowMillis;
        } else if ("list".equals(operation)) {
            limit = anonymous ? policy.listAnonymousLimit : policy.listAuthenticatedLimit;
            window = policy.listWindowMillis;
        } else if ("random".equals(operation)) {
            limit = anonymous ? policy.randomAnonymousLimit : policy.randomAuthenticatedLimit;
            window = policy.randomWindowMillis;
        } else if ("comments".equals(operation)) {
            limit = anonymous ? policy.commentsAnonymousLimit : policy.commentsAuthenticatedLimit;
            window = policy.commentsWindowMillis;
        } else if ("tag-ids".equals(operation)) {
            limit = policy.tagIdsLimit;
            window = policy.tagIdsWindowMillis;
        } else {
            limit = anonymous ? policy.detailAnonymousLimit : policy.detailAuthenticatedLimit;
            window = policy.detailWindowMillis;
        }
        List<ApiRateLimiter.Rule> rules = Collections.singletonList(
            new ApiRateLimiter.Rule(operation + "-ip", limit, window));
        return proceedWithLimits(chain, request, rules);
    }

    private Response proceedServerAuthoritative(Chain chain, Request request, long fallbackWindow,
                                               String operation)
        throws IOException {
        String cooldownKey = "server-429:" + operation;
        long localWait = limiter.cooldownRemaining(cooldownKey);
        if (localWait > 0) throw new ApiRateLimitException(localWait, true);
        Response response = chain.proceed(request);
        if (response.code() != 429) return response;
        long retryAfter = limiter.onServerRateLimited(cooldownKey, response.header("Retry-After"),
            fallbackWindow);
        response.close();
        throw new ApiRateLimitException(retryAfter);
    }

    private Response proceedWithLimits(Chain chain, Request request, List<ApiRateLimiter.Rule> rules) throws IOException {
        return proceedWithLimits(chain, request, rules, 0);
    }

    private Response proceedWithLimits(Chain chain, Request request, List<ApiRateLimiter.Rule> rules,
                                       long invalidRetryAfterFallbackMillis) throws IOException {
        long wait = limiter.tryAcquire(rules);
        if (wait > 0) throw new ApiRateLimitException(wait, true);
        Response response = chain.proceed(request);
        if (response.code() == 429) {
            String retryAfterHeader = response.header("Retry-After");
            if (invalidRetryAfterFallbackMillis > 0
                && ApiRateLimiter.parseRetryAfter(retryAfterHeader, System.currentTimeMillis()) < 0)
                retryAfterHeader = null;
            long retryAfter = limiter.onRateLimited(rules, retryAfterHeader);
            response.close();
            throw new ApiRateLimitException(retryAfter);
        }
        return response;
    }
}
