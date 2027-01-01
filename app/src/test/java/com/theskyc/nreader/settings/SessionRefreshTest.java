package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;

import com.theskyc.nreader.api.ApiRateLimitException;

import okhttp3.Cookie;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okhttp3.Request;
import okhttp3.RequestBody;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SessionRefreshTest {
    @Rule public final AccountRuntimeTestScope accountRuntimeScope = new AccountRuntimeTestScope();

    private Application context;
    private OkHttpClient original;
    private final HttpUrl origin = HttpUrl.get("https://nhentai.net/");

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        original = Global.client;
        AuthSessionStore.clear(context);
        assertTrue(AuthSessionStore.replace(context, cookies("old"), null));
    }

    @After public void cleanup() {
        Global.client = original;
        AuthSessionStore.clear(context);
    }

    private java.util.List<Cookie> cookies(String value) {
        return Arrays.asList(Cookie.parse(origin, "access_token=" + value + "; Max-Age=3600; Secure; Path=/"),
            Cookie.parse(origin, "refresh_token=refresh; Max-Age=7200; Secure; HttpOnly; Path=/"));
    }

    private Response response(okhttp3.Request request) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(ResponseBody.create("{\"access_token\":\"new\",\"refresh_token\":\"new-refresh\"}", null)).build();
    }

    @Test public void refreshReusesNewTokenForConcurrentRejection() {
        String identity = AuthSessionStore.identity(context);
        int[] calls = {0};
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            calls[0]++;
            assertEquals("/api/v2/auth/refresh", chain.request().url().encodedPath());
            return response(chain.request());
        }).build();
        assertEquals("new", SessionRefresh.access(context, identity, "old").token);
        assertEquals("new", SessionRefresh.access(context, identity, "old").token);
        assertEquals(1, calls[0]);
    }

    @Test public void concurrentRefreshCallsShareOneNetworkRequest() throws Exception {
        String identity = AuthSessionStore.identity(context);
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            calls.incrementAndGet();
            entered.countDown();
            try {
                if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    throw new java.io.IOException("Refresh fixture timed out");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new java.io.IOException(exception);
            }
            return response(chain.request());
        }).build();
        java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<String> first = executor.submit(() -> SessionRefresh.access(context, identity, "old").token);
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            java.util.concurrent.CountDownLatch secondStarted = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Future<String> second = executor.submit(() -> {
                secondStarted.countDown();
                return SessionRefresh.access(context, identity, "old").token;
            });
            assertTrue(secondStarted.await(5, java.util.concurrent.TimeUnit.SECONDS));
            release.countDown();
            assertEquals("new", first.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("new", second.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, calls.get());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test public void transientRefreshFailurePreservesSessionAndRetriesAfterCooldown() {
        String identity = AuthSessionStore.identity(context);
        int[] calls = {0};
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            if (++calls[0] == 1) throw new java.io.IOException("Temporary network failure");
            return response(chain.request());
        }).build();
        assertEquals(AccountSessionException.Reason.TEMPORARY, SessionRefresh.access(context, identity, "old").reason);
        assertEquals(identity, AuthSessionStore.identity(context));
        assertNull(AuthSessionStore.accessToken(context));
        assertNull(SessionRefresh.access(context, identity, null).token);
        assertEquals(1, calls[0]);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(31));
        assertEquals("new", SessionRefresh.access(context, identity, null).token);
        assertEquals(identity, AuthSessionStore.identity(context));
        assertEquals(2, calls[0]);
    }

    @Test public void refreshRateLimitCooldownUsesServerDeadline() {
        String identity = AuthSessionStore.identity(context);
        int[] calls = {0};
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            calls[0]++;
            if (calls[0] == 1) throw new ApiRateLimitException(120000);
            return response(chain.request());
        }).build();
        assertEquals(120000, ((ApiRateLimitException) SessionRefresh.access(context, identity, "old")
            .failure()).getRetryAfterMillis());
        assertTrue(SessionRefresh.access(context, identity, null).failure() instanceof ApiRateLimitException);
        assertEquals(1, calls[0]);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(119));
        assertEquals(1000, ((ApiRateLimitException) SessionRefresh.access(context, identity, null)
            .failure()).getRetryAfterMillis());
        assertEquals(1, calls[0]);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(1));
        assertEquals("new", SessionRefresh.access(context, identity, null).token);
        assertEquals(2, calls[0]);
    }

    @Test public void malformedRefreshTokensCannotReplaceSession() {
        String identity = AuthSessionStore.identity(context);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(ResponseBody.create("{\"access_token\":123,\"refresh_token\":\"fixture\"}", null)).build()).build();
        assertEquals(AccountSessionException.Reason.TEMPORARY, SessionRefresh.access(context, identity, "old").reason);
        assertEquals(identity, AuthSessionStore.identity(context));
        assertNull(AuthSessionStore.accessToken(context));
    }

    @Test public void forbiddenRefreshPreservesTheStoredSession() {
        String identity = AuthSessionStore.identity(context);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(403).message("Forbidden").body(ResponseBody.create("", null)).build()).build();
        assertEquals(AccountSessionException.Reason.TEMPORARY, SessionRefresh.access(context, identity, "old").reason);
        assertEquals(identity, AuthSessionStore.identity(context));
    }

    @Test public void refreshCannotOverwriteReplacementAccount() {
        String identity = AuthSessionStore.identity(context);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            assertTrue(AuthSessionStore.replace(context, cookies("replacement"), null));
            return response(chain.request());
        }).build();
        assertEquals(AccountSessionException.Reason.STALE, SessionRefresh.access(context, identity, "old").reason);
        assertNotEquals(identity, AuthSessionStore.identity(context));
        assertEquals("replacement", AuthSessionStore.accessToken(context));
    }

    @Test public void publicReadDoesNotFallBackWhenAccountChangesDuringRefresh() throws Exception {
        context.getSharedPreferences("Auth", 0).edit().putLong("session_access_expiry", 0).commit();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            assertTrue(AuthSessionStore.replace(context, cookies("replacement"), null));
            return response(chain.request());
        }).build();
        int[] requests = {0};
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                requests[0]++;
                return response(chain.request());
            }).build();
        try {
            client.newCall(new Request.Builder().url("https://nhentai.net/api/v2/galleries").build()).execute();
            org.junit.Assert.fail("A request from the previous account must not continue anonymously");
        } catch (java.io.IOException expected) {
            assertEquals(0, requests[0]);
            assertEquals("replacement", AuthSessionStore.accessToken(context));
        }
    }

    @Test public void publicReadDoesNotFallBackToAnotherRejectedSession() throws Exception {
        context.getSharedPreferences("Auth", 0).edit().putLong("session_access_expiry", 0).commit();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            assertTrue(AuthSessionStore.replace(context, cookies("replacement"), null));
            AuthSessionStore.rejectIfCurrent(context, AuthSessionStore.identity(context));
            return response(chain.request());
        }).build();
        int[] requests = {0};
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                requests[0]++;
                return response(chain.request());
            }).build();
        try {
            client.newCall(new Request.Builder().url("https://nhentai.net/api/v2/galleries").build()).execute();
            org.junit.Assert.fail("A different rejected session must not permit an old request");
        } catch (java.io.IOException expected) {
            assertEquals(0, requests[0]);
            assertNull(AuthSessionStore.identity(context));
            assertTrue(AuthSessionStore.hasStoredSession(context));
        }
    }

    @Test public void unauthorizedPublicReadDoesNotRetryAfterSessionReplacement() throws Exception {
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            assertTrue(AuthSessionStore.replace(context, cookies("replacement"), null));
            AuthSessionStore.rejectIfCurrent(context, AuthSessionStore.identity(context));
            return response(chain.request());
        }).build();
        int[] requests = {0};
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                requests[0]++;
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(401).message("Unauthorized").body(ResponseBody.create("", null)).build();
            }).build();
        try {
            client.newCall(new Request.Builder().url("https://nhentai.net/api/v2/galleries").build()).execute();
            org.junit.Assert.fail("A request from the previous session must not be retried");
        } catch (AccountSessionException expected) {
            assertEquals(AccountSessionException.Reason.STALE, expected.getReason());
            assertEquals(1, requests[0]);
            assertNull(AuthSessionStore.identity(context));
            assertTrue(AuthSessionStore.hasStoredSession(context));
        }
    }

    @Test public void anonymousFallbackResponseIsDiscardedAfterAccountSwitch() throws Exception {
        context.getSharedPreferences("Auth", 0).edit().putLong("session_access_expiry", 0).commit();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(401).message("Unauthorized").body(ResponseBody.create("", null)).build()).build();
        int[] requests = {0};
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                requests[0]++;
                assertNull(chain.request().header("Authorization"));
                assertTrue(AuthSessionStore.replace(context, cookies("replacement"), null));
                return response(chain.request());
            }).build();
        try {
            client.newCall(new Request.Builder().url("https://nhentai.net/api/v2/galleries").build()).execute();
            org.junit.Assert.fail("A response from the previous session must be discarded");
        } catch (java.io.IOException expected) {
            assertEquals(1, requests[0]);
            assertEquals("replacement", AuthSessionStore.accessToken(context));
        }
    }

    @Test public void rejectedWriteReturnsBeforeRefreshAndIsNotReplayed() throws Exception {
        String identity = AuthSessionStore.identity(context);
        int[] refreshes = {0};
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            refreshes[0]++;
            return response(chain.request());
        }).build();
        int[] writes = {0};
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                writes[0]++;
                boolean fresh = "User new".equals(chain.request().header("Authorization"));
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(fresh ? 200 : 401).message(fresh ? "OK" : "Unauthorized")
                    .body(ResponseBody.create("", null)).build();
            }).build();
        Request request = new Request.Builder().url("https://nhentai.net/api/v2/galleries/1/favorite")
            .tag(ApiAuthInterceptor.ExpectedIdentity.class, new ApiAuthInterceptor.ExpectedIdentity(identity))
            .post(RequestBody.EMPTY).build();
        try (Response first = client.newCall(request).execute()) {
            assertEquals(401, first.code());
        }
        assertEquals(1, writes[0]);
        assertEquals(0, refreshes[0]);
        assertNull(AuthSessionStore.accessToken(context));
        try (Response next = client.newCall(request).execute()) {
            assertEquals(200, next.code());
        }
        assertEquals(2, writes[0]);
        assertEquals(1, refreshes[0]);
    }

    @Test public void failedRefreshDoesNotReuseRejectedAccessToken() {
        String identity = AuthSessionStore.identity(context);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(401).message("Unauthorized").body(ResponseBody.create("", null)).build()).build();
        assertNull(SessionRefresh.access(context, identity, "old").token);
        assertNull(AuthSessionStore.accessToken(context));
        assertNull(SessionRefresh.access(context, identity, null).token);
    }

    @Test public void rejectedRefreshStillAllowsPublicReadWithoutCredentials() throws Exception {
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(401).message("Unauthorized").body(ResponseBody.create("", null)).build()).build();
        java.util.List<String> authorization = new java.util.ArrayList<>();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                authorization.add(chain.request().header("Authorization"));
                boolean authenticated = chain.request().header("Authorization") != null;
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(authenticated ? 401 : 200).message("fixture")
                    .body(ResponseBody.create("{}", null)).build();
            }).build();
        try (Response response = client.newCall(new Request.Builder()
            .url("https://nhentai.net/api/v2/galleries").build()).execute()) {
            assertEquals(200, response.code());
        }
        assertEquals(2, authorization.size());
        assertEquals("User old", authorization.get(0));
        assertNull(authorization.get(1));
        assertNull(AuthSessionStore.identity(context));
        assertTrue(AuthSessionStore.hasStoredSession(context));
    }

    @Test public void rejectedRefreshDoesNotRetryAccountBoundReadAnonymously() throws Exception {
        String identity = AuthSessionStore.identity(context);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(401).message("Unauthorized").body(ResponseBody.create("", null)).build()).build();
        int[] requests = {0};
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                requests[0]++;
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(401).message("Unauthorized").body(ResponseBody.create("", null)).build();
            }).build();
        try {
            client.newCall(new Request.Builder().url("https://nhentai.net/api/v2/favorites")
                .tag(ApiAuthInterceptor.ExpectedIdentity.class, new ApiAuthInterceptor.ExpectedIdentity(identity))
                .build()).execute();
            org.junit.Assert.fail("Account-bound reads must not fall back to an anonymous request");
        } catch (java.io.IOException expected) {
            assertEquals(1, requests[0]);
            assertNull(AuthSessionStore.identity(context));
        }
    }

    @Test public void accessTokenIsNotUrlDecoded() {
        assertTrue(AuthSessionStore.replace(context, AuthSessionStore.tokenCookies("a%2Fb+c", "refresh"), null));
        String identity = AuthSessionStore.identity(context);
        assertEquals("a%2Fb+c", SessionRefresh.access(context, identity, null).token);
    }
}
