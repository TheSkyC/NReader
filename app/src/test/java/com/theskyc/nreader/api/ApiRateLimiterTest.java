// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

public class ApiRateLimiterTest {
    private static final class FakeClock implements ApiRateLimiter.Clock {
        long elapsed = 1000;
        long wall = 784111777000L;
        @Override public long elapsedMillis() { return elapsed; }
        @Override public long wallMillis() { return wall; }
    }

    private static ApiRateLimiter.Rule rule(String key, int limit, long window) {
        return new ApiRateLimiter.Rule(key, limit, window);
    }

    @Test public void slidingWindowExpiresAtBoundary() {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock);
        List<ApiRateLimiter.Rule> rules = Collections.singletonList(rule("search", 2, 60000));
        assertEquals(0, limiter.tryAcquire(rules));
        clock.elapsed += 1000;
        assertEquals(0, limiter.tryAcquire(rules));
        assertEquals(59000, limiter.tryAcquire(rules));
        clock.elapsed += 59000;
        assertEquals(0, limiter.tryAcquire(rules));
        assertEquals(1000, limiter.tryAcquire(rules));
    }

    @Test public void failedMultiScopeReservationDoesNotConsumeOtherScope() {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock);
        ApiRateLimiter.Rule ip = rule("ip", 2, 60000);
        ApiRateLimiter.Rule user = rule("user", 1, 60000);
        assertEquals(0, limiter.tryAcquire(Collections.singletonList(user)));
        assertEquals(60000, limiter.tryAcquire(Arrays.asList(ip, user)));
        assertEquals(0, limiter.tryAcquire(Collections.singletonList(ip)));
        assertEquals(0, limiter.tryAcquire(Collections.singletonList(ip)));
    }

    @Test public void differentLimitsShareSameIpHistory() {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock);
        assertEquals(0, limiter.tryAcquire(Collections.singletonList(rule("search-ip", 2, 60000))));
        assertEquals(60000, limiter.tryAcquire(Collections.singletonList(rule("search-ip", 1, 60000))));
        assertEquals(0, limiter.tryAcquire(Collections.singletonList(rule("search-ip", 2, 60000))));
    }

    @Test public void startupBudgetExpiresWithoutDiscardingSentRequests() {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock, true);
        List<ApiRateLimiter.Rule> rules = Collections.singletonList(rule("search", 4, 60000));
        clock.elapsed += 10000;
        assertEquals(0, limiter.tryAcquire(rules));
        assertEquals(0, limiter.tryAcquire(rules));
        assertEquals(50000, limiter.tryAcquire(rules));
        clock.elapsed += 50000;
        assertEquals(0, limiter.tryAcquire(rules));
        assertEquals(0, limiter.tryAcquire(rules));
        assertEquals(10000, limiter.tryAcquire(rules));
        clock.elapsed += 10000;
        assertEquals(0, limiter.tryAcquire(rules));
    }

    @Test public void startupBudgetSharesHistoryAcrossCredentialChanges() {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock, true);
        List<ApiRateLimiter.Rule> anonymous = Collections.singletonList(rule("search", 3, 60000));
        List<ApiRateLimiter.Rule> authenticated = Collections.singletonList(rule("search", 6, 60000));
        assertEquals(0, limiter.tryAcquire(authenticated));
        assertEquals(60000, limiter.tryAcquire(anonymous));
        assertEquals(0, limiter.tryAcquire(authenticated));
        assertEquals(0, limiter.tryAcquire(authenticated));
        assertEquals(60000, limiter.tryAcquire(authenticated));
    }

    @Test public void serverWaitIsNeverShortened() {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock);
        List<ApiRateLimiter.Rule> rules = Collections.singletonList(rule("search", 10, 60000));
        limiter.onRateLimited(rules, "120");
        limiter.onRateLimited(rules, "1");
        assertEquals(120000, limiter.tryAcquire(rules));
        clock.elapsed += 120000;
        assertEquals(0, limiter.tryAcquire(rules));
    }

    @Test public void invalidServerHintUsesRuleWindow() {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock);
        List<ApiRateLimiter.Rule> rules = Arrays.asList(rule("ip", 10, 60000), rule("user", 7, 300000));
        limiter.onRateLimited(rules, "invalid");
        assertEquals(300000, limiter.tryAcquire(rules));
    }

    @Test public void retryAfterSupportsHttpDateAndOverflow() {
        assertEquals(3000, ApiRateLimiter.parseRetryAfter("Sun, 06 Nov 1994 08:49:40 GMT", 784111777000L));
        assertEquals(3000, ApiRateLimiter.parseRetryAfter("Sunday, 06-Nov-94 08:49:40 GMT", 784111777000L));
        assertEquals(3000, ApiRateLimiter.parseRetryAfter("Sun Nov  6 08:49:40 1994", 784111777000L));
        assertEquals(-1, ApiRateLimiter.parseRetryAfter("Sun, 06 Nov 1994 08:49:40 GMT", 784111781000L));
        assertEquals(-1, ApiRateLimiter.parseRetryAfter("Sunday, 31-Feb-94 08:49:40 GMT", 784111777000L));
        assertEquals(Long.MAX_VALUE, ApiRateLimiter.parseRetryAfter("999999999999999999999999", 0));
        assertEquals(-1, ApiRateLimiter.parseRetryAfter("-1", 0));
    }

    @Test public void zeroRetryAfterStillAppliesMinimumBackoff() {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock);
        List<ApiRateLimiter.Rule> rules = Collections.singletonList(rule("search", 10, 60000));
        assertEquals(1000, limiter.onRateLimited(rules, "0"));
        assertEquals(1000, limiter.tryAcquire(rules));
    }

    @Test public void reportedServerWaitIncludesFallbackAndLocalWindow() {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock);
        List<ApiRateLimiter.Rule> rules = Collections.singletonList(rule("search", 1, 60000));
        assertEquals(0, limiter.tryAcquire(rules));
        assertEquals(60000, limiter.onRateLimited(rules, "1"));
        assertEquals(60000, limiter.onRateLimited(rules, null));
    }

    @Test public void serverAuthoritativeCooldownIsSharedByOperationAndUsesFallback() {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock);
        assertEquals(60000, limiter.onServerRateLimited("server-429:favorites", "invalid", 60000));
        assertEquals(60000, limiter.cooldownRemaining("server-429:favorites"));
        assertEquals(0, limiter.cooldownRemaining("server-429:blacklist"));
        clock.elapsed += 60000;
        assertEquals(0, limiter.cooldownRemaining("server-429:favorites"));
    }

    @Test public void serverAuthoritativeCooldownHonorsLongerRetryAfter() {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock);
        assertEquals(120000, limiter.onServerRateLimited("server-429:archive", "120", 300000));
        clock.elapsed += 120000;
        assertEquals(0, limiter.cooldownRemaining("server-429:archive"));
    }

    @Test public void serverAuthoritativeCooldownHonorsValidZeroRetryAfter() {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock);
        assertEquals(1000, limiter.onServerRateLimited("server-429:archive", "0", 300000));
        assertEquals(1000, limiter.cooldownRemaining("server-429:archive"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void duplicateScopesAreRejected() {
        FakeClock clock = new FakeClock();
        new ApiRateLimiter(clock).tryAcquire(Arrays.asList(rule("ip", 1, 60000), rule("ip", 2, 60000)));
    }

    @Test public void concurrentReservationsCannotExceedLimit() throws Exception {
        FakeClock clock = new FakeClock();
        ApiRateLimiter limiter = new ApiRateLimiter(clock);
        List<ApiRateLimiter.Rule> rules = Collections.singletonList(rule("search", 1, 60000));
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger();
        Runnable request = () -> {
            try {
                start.await();
                if (limiter.tryAcquire(rules) == 0) accepted.incrementAndGet();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        };
        Thread first = new Thread(request);
        Thread second = new Thread(request);
        first.start();
        second.start();
        start.countDown();
        first.join();
        second.join();
        assertEquals(1, accepted.get());
    }
}
