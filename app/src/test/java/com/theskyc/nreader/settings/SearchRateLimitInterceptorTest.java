// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import com.theskyc.nreader.api.ApiRateLimitException;
import com.theskyc.nreader.api.ApiRateLimiter;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class SearchRateLimitInterceptorTest {
    private static final class FakeClock implements ApiRateLimiter.Clock {
        long elapsed = 1000;
        @Override public long elapsedMillis() { return elapsed; }
        @Override public long wallMillis() { return 0; }
    }

    private static final class FixtureServer implements AutoCloseable {
        final ServerSocket socket;
        final AtomicInteger requests = new AtomicInteger();
        final Thread worker;
        volatile boolean redirect;
        volatile boolean rateLimited;
        volatile String retryAfter = "120";

        FixtureServer() throws Exception {
            socket = new ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"));
            worker = new Thread(() -> {
                while (!socket.isClosed()) {
                    try (Socket client = socket.accept()) {
                        client.setSoTimeout(5000);
                        BufferedReader input = new BufferedReader(new InputStreamReader(
                            client.getInputStream(), StandardCharsets.US_ASCII));
                        String line = input.readLine();
                        if (line == null || line.isEmpty()) continue;
                        while ((line = input.readLine()) != null && !line.isEmpty()) { }
                        requests.incrementAndGet();
                        String status = rateLimited ? "429 Too Many Requests" : redirect ? "302 Found" : "200 OK";
                        String headers = rateLimited && retryAfter != null ? "Retry-After: " + retryAfter + "\r\n"
                            : redirect ? "Location: /api/v2/search?query=redirect\r\n" : "";
                        client.getOutputStream().write(("HTTP/1.1 " + status + "\r\n" + headers
                            + "Content-Length: 2\r\nConnection: close\r\n\r\n{}")
                            .getBytes(StandardCharsets.US_ASCII));
                        client.getOutputStream().flush();
                    } catch (java.io.IOException exception) {
                        if (!socket.isClosed()) throw new RuntimeException(exception);
                    }
                }
            });
            worker.start();
        }

        String url(String path) { return "http://127.0.0.1:" + socket.getLocalPort() + path; }

        @Override public void close() throws Exception {
            socket.close();
            worker.join(5000);
        }
    }

    private static OkHttpClient client(FakeClock clock) {
        return new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> request.url().encodedPath().equals("/api/v2/search"),
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60, 20, 30, 60, 30, 60, 60, 10, 7, 10, 300, 6, "fixture"))).build();
    }

    private static Response send(OkHttpClient client, FixtureServer server, String path, boolean authenticated)
        throws Exception {
        Request.Builder request = new Request.Builder().url(server.url(path));
        if (authenticated) request.header("Authorization", "Key fixture");
        return client.newCall(request.build()).execute();
    }

    private static Response postArchive(OkHttpClient client, FixtureServer server, String path, String authorization)
        throws Exception {
        Request.Builder request = new Request.Builder().url(server.url(path))
            .post(okhttp3.RequestBody.create("", null));
        if (authorization != null) request.header("Authorization", authorization);
        return client.newCall(request.build()).execute();
    }

    private static Response postMutation(OkHttpClient client, FixtureServer server, String path,
                                         String method, String authorization) throws Exception {
        Request.Builder request = new Request.Builder().url(server.url(path))
            .method(method, "DELETE".equals(method) ? null : okhttp3.RequestBody.create("{}", null));
        if (authorization != null) request.header("Authorization", authorization);
        return client.newCall(request.build()).execute();
    }

    @Test public void archiveReservationsAreSharedAcrossFormatsAndAuthenticationHeaders() throws Exception {
        for (int limitingScope = 0; limitingScope < 3; limitingScope++) {
            FakeClock clock = new FakeClock();
            int ipLimit = limitingScope == 0 ? 1 : 10;
            int userLimit = limitingScope == 1 ? 1 : 10;
            int keyOwnerLimit = limitingScope == 2 ? 1 : 10;
            OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
                new ApiRateLimiter(clock), request -> true,
                () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60, 20, 30, 60,
                    30, 60, 60, ipLimit, userLimit, keyOwnerLimit, 300, 6, "fixture"))).build();
            try (FixtureServer server = new FixtureServer()) {
                postArchive(client, server, "/api/v2/galleries/1/download?format=zip", "User first").close();
                try {
                    postArchive(client, server, "/api/v2/galleries/2/download?format=cbz", "Key second").close();
                    fail("Expected shared archive scope limit " + limitingScope);
                } catch (ApiRateLimitException expected) {
                    assertEquals(300000, expected.getRetryAfterMillis());
                    assertEquals(true, expected.isLocal());
                }
                postArchive(client, server, "/api/v2/galleries/2/download?format=torrent", "User first").close();
                assertEquals(2, server.requests.get());
                clock.elapsed += 300000;
                postArchive(client, server, "/api/v2/galleries/2/download?format=cbz", "Key second").close();
                assertEquals(3, server.requests.get());
            }
        }
    }

    @Test public void archiveServer429CreatesSharedOperationCooldown() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60, 20, 30, 60,
                30, 60, 60, 10, 7, 10, 300, 6, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            try {
                postArchive(client, server, "/api/v2/galleries/1/download", "Key first").close();
                fail("Expected server rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(false, expected.isLocal());
            }
            server.rateLimited = false;
            try {
                postArchive(client, server, "/api/v2/galleries/2/download?format=zip", "User second").close();
                fail("Expected shared operation cooldown");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(true, expected.isLocal());
            }
            assertEquals(1, server.requests.get());
            clock.elapsed += 120000;
            postArchive(client, server, "/api/v2/galleries/2/download?format=zip", "User second").close();
            assertEquals(2, server.requests.get());
        }
    }

    @Test public void mutationServer429CreatesCooldownWithoutLocalReplayPolicy() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60, 20, 30, 60,
                30, 60, 60, 10, 7, 10, 300, 6, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            try {
                postMutation(client, server, "/api/v2/galleries/1/favorite", "POST", "User first").close();
                fail("Expected server rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(false, expected.isLocal());
            }
            server.rateLimited = false;
            try {
                postMutation(client, server, "/api/v2/galleries/2/favorite", "DELETE", "User second").close();
                fail("Expected shared mutation cooldown");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(true, expected.isLocal());
            }
            assertEquals(1, server.requests.get());
            clock.elapsed += 120000;
            postMutation(client, server, "/api/v2/galleries/2/favorite", "DELETE", "User second").close();
            assertEquals(2, server.requests.get());
        }
    }

    @Test public void anonymousAccountRead429CreatesServerCooldown() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60, 20, 30, 60,
                30, 60, 60, 10, 7, 10, 300, 6, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            try {
                send(client, server, "/api/v2/favorites", false).close();
                fail("Expected anonymous account read rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(false, expected.isLocal());
            }
            server.rateLimited = false;
            try {
                send(client, server, "/api/v2/favorites", false).close();
                fail("Expected anonymous account read cooldown");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(true, expected.isLocal());
            }
            assertEquals(1, server.requests.get());
        }
    }

    @Test public void anonymousAccountMutationUsesMutationFallbackWindow() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60, 20, 30, 60,
                30, 60, 60, 10, 7, 10, 300, 6, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            server.retryAfter = "0";
            try {
                postMutation(client, server, "/api/v2/galleries/1/favorite", "POST", null).close();
                fail("Expected anonymous account mutation rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
                assertEquals(false, expected.isLocal());
            }
            server.rateLimited = false;
            try {
                postMutation(client, server, "/api/v2/galleries/1/favorite", "POST", null).close();
                fail("Expected anonymous account mutation cooldown");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
                assertEquals(true, expected.isLocal());
            }
            assertEquals(1, server.requests.get());
        }
    }

    @Test public void sessionRefresh429CreatesSeparateCooldown() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60, 20, 30, 60,
                30, 60, 60, 10, 7, 10, 300, 6, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            try {
                postMutation(client, server, "/api/v2/auth/refresh", "POST", null).close();
                fail("Expected session refresh rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(false, expected.isLocal());
            }
            server.rateLimited = false;
            try {
                postMutation(client, server, "/api/v2/auth/refresh", "POST", null).close();
                fail("Expected session refresh cooldown");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(true, expected.isLocal());
            }
            assertEquals(1, server.requests.get());
        }
    }

    @Test public void loginBootstrapEndpointsUseSeparateServerAuthoritativeCooldowns() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60, 20, 30, 60,
                30, 60, 60, 10, 7, 10, 300, 6, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            String[] paths = {"/api/v2/captcha", "/api/v2/pow?action=login", "/api/v2/auth/login"};
            for (String path : paths) {
                try {
                    if (path.endsWith("/auth/login"))
                        postMutation(client, server, path, "POST", null).close();
                    else send(client, server, path, false).close();
                    fail("Expected server rate limit for " + path);
                } catch (ApiRateLimitException expected) {
                    assertEquals(120000, expected.getRetryAfterMillis());
                    assertEquals(false, expected.isLocal());
                }
            }
            server.rateLimited = false;
            for (String path : paths) {
                try {
                    if (path.endsWith("/auth/login"))
                        postMutation(client, server, path, "POST", null).close();
                    else send(client, server, path, false).close();
                    fail("Expected operation cooldown for " + path);
                } catch (ApiRateLimitException expected) {
                    assertEquals(120000, expected.getRetryAfterMillis());
                    assertEquals(true, expected.isLocal());
                }
            }
            assertEquals(3, server.requests.get());
        }
    }

    @Test public void ambiguousArchiveFormatsRemainServerAuthoritative() throws Exception {
        for (String query : new String[]{"?format=torrent&format=zip", "?format=", "?format=unknown", "?format=ZIP"}) {
            FakeClock clock = new FakeClock();
            OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
                new ApiRateLimiter(clock), request -> true,
                () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60, 20, 30, 60,
                    30, 60, 60, 10, 1, 10, 300, 6, "fixture"))).build();
            try (FixtureServer server = new FixtureServer()) {
                postArchive(client, server, "/api/v2/galleries/1/download" + query, "User first").close();
                postArchive(client, server, "/api/v2/galleries/2/download", "User first").close();
                assertEquals(2, server.requests.get());
            }
        }
    }

    @Test public void unclassifiedTrustedApiUsesServerCooldownWithoutGuessedQuota() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60, 20, 30, 60,
                30, 60, 60, 10, 7, 10, 300, 6, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            try {
                send(client, server, "/api/v2/future-operation", false).close();
                fail("Expected server rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(false, expected.isLocal());
            }
            server.rateLimited = false;
            try {
                send(client, server, "/api/v2/future-operation", false).close();
                fail("Expected shared server cooldown");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(true, expected.isLocal());
            }
            assertEquals(1, server.requests.get());
        }
    }

    @Test public void anonymousRequestsStopAndResumeAtWindowBoundary() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = client(clock);
        try (FixtureServer server = new FixtureServer()) {
            for (int count = 0; count < 10; count++) {
                try (Response response = send(client, server, "/api/v2/search?query=test", false)) {
                    assertEquals(200, response.code());
                }
            }
            try {
                send(client, server, "/api/v2/search?query=other", false).close();
                fail("Expected local rate limit");
            } catch (ApiRateLimitException exception) {
                assertEquals(60000, exception.getRetryAfterMillis());
            }
            assertEquals(10, server.requests.get());
            clock.elapsed += 60000;
            try (Response response = send(client, server, "/api/v2/search?query=test", false)) {
                assertEquals(200, response.code());
            }
        }
    }

    @Test public void galleryIdsShareQuotaButOtherOperationsUseSeparateBuckets() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 2, 4, 60, 1, 2, 60, 20, 30, 60, 30, 60, 60, 10, 7, 10, 300, 6, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            send(client, server, "/api/v2/galleries/1?include=related", false).close();
            send(client, server, "/api/v2/galleries/2", false).close();
            try {
                send(client, server, "/api/v2/galleries/3", false).close();
                fail("Expected shared detail limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
            }
            send(client, server, "/api/v2/galleries/3", true).close();
            send(client, server, "/api/v2/search", false).close();
            send(client, server, "/api/v2/galleries/random", false).close();
            send(client, server, "/api/v2/galleries/3/comments", false).close();
            assertEquals(6, server.requests.get());
            clock.elapsed += 60000;
            send(client, server, "/api/v2/galleries/3", false).close();
        }
    }

    @Test public void tagIdsUseTheirOwnIpQuota() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60,
                20, 30, 60, 30, 60, 60, 1, 7, 10, 300, 1, 60, 6, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            send(client, server, "/api/v2/tags/ids?ids=1,2", false).close();
            try {
                send(client, server, "/api/v2/tags/ids?ids=3,4", true).close();
                fail("Expected tag ID rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
                assertEquals(true, expected.isLocal());
            }
            send(client, server, "/api/v2/search?query=tag", false).close();
            assertEquals(2, server.requests.get());
            clock.elapsed += 60000;
            send(client, server, "/api/v2/tags/ids?ids=5", false).close();
        }
    }

    @Test public void accountReadOperationsDoNotInventPrincipalBuckets() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60,
                20, 30, 60, 30, 60, 60, 10, 7, 10, 300, 15, 60, 8, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            for (int count = 0; count < 15; count++)
                send(client, server, "/api/v2/favorites?page=" + (count + 1), true).close();
            send(client, server, "/api/v2/favorites?page=16", true).close();
            send(client, server, "/api/v2/blacklist", true).close();
            send(client, server, "/api/v2/blacklist/ids", true).close();
            send(client, server, "/api/v2/favorites", false).close();
            assertEquals(19, server.requests.get());
        }
    }

    @Test public void accountReadServer429CreatesSharedOperationCooldown() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60,
                20, 30, 60, 30, 60, 60, 10, 7, 10, 300, 15, 60, 8, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            try {
                send(client, server, "/api/v2/favorites", true).close();
                fail("Expected server rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(false, expected.isLocal());
            }
            server.rateLimited = false;
            try {
                send(client, server, "/api/v2/favorites", true).close();
                fail("Expected shared operation cooldown");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(true, expected.isLocal());
            }
            try {
                send(client, server, "/api/v2/favorites", false).close();
                fail("Expected cooldown to span authentication changes");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(true, expected.isLocal());
            }
            assertEquals(1, server.requests.get());
            clock.elapsed += 120000;
            send(client, server, "/api/v2/favorites", true).close();
            assertEquals(2, server.requests.get());
        }
    }

    @Test public void blacklistMutationCooldownIsSharedAcrossAuthenticationModes() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60,
                20, 30, 60, 30, 60, 60, 10, 7, 10, 300, 15, 60, 8, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            try {
                postMutation(client, server, "/api/v2/blacklist", "POST", null).close();
                fail("Expected anonymous blacklist mutation rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(false, expected.isLocal());
            }

            server.rateLimited = false;
            try {
                postMutation(client, server, "/api/v2/blacklist", "POST", "User fixture").close();
                fail("Expected cooldown to span authentication changes");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(true, expected.isLocal());
            }
            assertEquals(1, server.requests.get());
            clock.elapsed += 120000;
            postMutation(client, server, "/api/v2/blacklist", "POST", "User fixture").close();
            assertEquals(2, server.requests.get());
        }
    }

    @Test public void commentMutationsShareCooldownAcrossMethodsAndGalleries() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60,
                20, 30, 60, 30, 60, 60, 10, 7, 10, 300, 15, 60, 8, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            try {
                postMutation(client, server, "/api/v2/galleries/10/comments", "POST", "User fixture").close();
                fail("Expected comment creation rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(false, expected.isLocal());
            }

            server.rateLimited = false;
            try {
                postMutation(client, server, "/api/v2/comments/42", "DELETE", null).close();
                fail("Expected comment mutation cooldown across methods and auth modes");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(true, expected.isLocal());
            }
            assertEquals(1, server.requests.get());
            clock.elapsed += 120000;
            postMutation(client, server, "/api/v2/comments/42", "DELETE", "User fixture").close();
            assertEquals(2, server.requests.get());
        }
    }

    @Test public void serverAuthoritativeOperationsUseFallbackForMissingOrInvalidRetryAfter() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60,
                20, 30, 60, 30, 60, 60, 10, 7, 10, 300, 15, 60, 8, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            server.retryAfter = null;
            try {
                postArchive(client, server, "/api/v2/galleries/1/download?format=zip", "User first").close();
                fail("Expected archive server rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(300000, expected.getRetryAfterMillis());
                assertEquals(false, expected.isLocal());
            }
            clock.elapsed += 300000;
            server.retryAfter = "not-a-duration";
            try {
                send(client, server, "/api/v2/favorites", true).close();
                fail("Expected account server rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
                assertEquals(false, expected.isLocal());
            }
        }
    }

    @Test public void serverAuthoritativeOperationsUsePolicyFallbackForZeroRetryAfter() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60,
                20, 30, 60, 30, 60, 60, 10, 7, 10, 300, 15, 60, 8, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            server.retryAfter = "0";
            try {
                postArchive(client, server, "/api/v2/galleries/1/download?format=zip", "User first").close();
                fail("Expected archive server rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(300000, expected.getRetryAfterMillis());
            }

            clock.elapsed += 300000;
            try {
                postMutation(client, server, "/api/v2/galleries/1/favorite", "POST", "User first").close();
                fail("Expected mutation server rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
            }

            clock.elapsed += 60000;
            try {
                send(client, server, "/api/v2/favorites", true).close();
                fail("Expected account read server rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
            }
            assertEquals(3, server.requests.get());
        }
    }

    @Test public void userProfileUsesSharedServerCooldownWithoutPrincipalBuckets() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 20, 45, 60, 15, 30, 60,
                20, 30, 60, 30, 60, 60, 10, 7, 10, 300, 15, 60, 8, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            for (int count = 0; count < 50; count++)
                send(client, server, "/api/v2/user", true).close();
            assertEquals(50, server.requests.get());

            server.rateLimited = true;
            try {
                send(client, server, "/api/v2/user", true).close();
                fail("Expected server rate limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(false, expected.isLocal());
            }
            server.rateLimited = false;
            try {
                send(client, server, "/api/v2/user", true).close();
                fail("Expected shared operation cooldown");
            } catch (ApiRateLimitException expected) {
                assertEquals(120000, expected.getRetryAfterMillis());
                assertEquals(true, expected.isLocal());
            }
            assertEquals(51, server.requests.get());
            clock.elapsed += 120000;
            send(client, server, "/api/v2/user", true).close();
            assertEquals(52, server.requests.get());
        }
    }

    @Test public void galleryListPagesShareTheirOwnQuotaAcrossAuthenticationModes() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 2, 4, 60, 1, 2, 60, 20, 30, 60, 30, 60, 60, 10, 7, 10, 300, 6, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            send(client, server, "/api/v2/galleries?page=1", false).close();
            try {
                send(client, server, "/api/v2/galleries?page=2", false).close();
                fail("Expected shared list limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
            }
            send(client, server, "/api/v2/galleries?page=2", true).close();
            try {
                send(client, server, "/api/v2/galleries?page=3", true).close();
                fail("Expected authenticated list limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
            }
            send(client, server, "/api/v2/galleries/123", false).close();
            send(client, server, "/api/v2/search", false).close();
            assertEquals(4, server.requests.get());
            clock.elapsed += 60000;
            send(client, server, "/api/v2/galleries?page=3", false).close();
        }
    }

    @Test public void commentsQuotaIsSharedAcrossGalleriesAndSeparateFromOtherOperations() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 2, 4, 60, 1, 2, 60, 1, 2, 60, 1, 2, 60, 10, 7, 10, 300, 6, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            send(client, server, "/api/v2/galleries/1/comments?page=1", false).close();
            try {
                send(client, server, "/api/v2/galleries/2/comments?page=2", false).close();
                fail("Expected shared comments limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
            }
            send(client, server, "/api/v2/galleries/2/comments", true).close();
            try {
                send(client, server, "/api/v2/galleries/3/comments", true).close();
                fail("Expected shared authentication history");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
            }
            send(client, server, "/api/v2/galleries/1/comments/count", false).close();
            send(client, server, "/api/v2/galleries/1", false).close();
            assertEquals(4, server.requests.get());
            clock.elapsed += 60000;
            send(client, server, "/api/v2/galleries/3/comments", false).close();
        }
    }

    @Test public void randomQuotaIsIndependentAndSharedAcrossAuthenticationModes() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> true,
            () -> new SearchRatePolicy(10, 20, 60, 2, 4, 60, 1, 2, 60, 1, 2, 60, 30, 60, 60, 10, 7, 10, 300, 6, "fixture"))).build();
        try (FixtureServer server = new FixtureServer()) {
            send(client, server, "/api/v2/galleries/random", false).close();
            try {
                send(client, server, "/api/v2/galleries/random", false).close();
                fail("Expected random limit");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
            }
            send(client, server, "/api/v2/galleries/random", true).close();
            try {
                send(client, server, "/api/v2/galleries/random", true).close();
                fail("Expected shared random history");
            } catch (ApiRateLimitException expected) {
                assertEquals(60000, expected.getRetryAfterMillis());
            }
            send(client, server, "/api/v2/galleries/123", false).close();
            send(client, server, "/api/v2/galleries", false).close();
            assertEquals(4, server.requests.get());
            clock.elapsed += 60000;
            send(client, server, "/api/v2/galleries/random", false).close();
        }
    }

    @Test public void authenticatedAndAnonymousRequestsShareHistory() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = client(clock);
        try (FixtureServer server = new FixtureServer()) {
            for (int count = 0; count < 10; count++) send(client, server, "/api/v2/search", false).close();
            send(client, server, "/api/v2/search", true).close();
            try {
                send(client, server, "/api/v2/search", false).close();
                fail("Expected local rate limit");
            } catch (ApiRateLimitException exception) {
                assertEquals(60000, exception.getRetryAfterMillis());
            }
            assertEquals(11, server.requests.get());
        }
    }

    @Test public void serverLimitBlocksLaterRequestsAndOtherPathsRemainAvailable() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = client(clock);
        try (FixtureServer server = new FixtureServer()) {
            server.rateLimited = true;
            try {
                send(client, server, "/api/v2/search", false).close();
                fail("Expected server rate limit");
            } catch (ApiRateLimitException exception) {
                assertEquals(120000, exception.getRetryAfterMillis());
                assertEquals(false, exception.isLocal());
            }
            try {
                send(client, server, "/api/v2/search", false).close();
                fail("Expected local rate limit");
            } catch (ApiRateLimitException exception) {
                assertEquals(120000, exception.getRetryAfterMillis());
                assertEquals(true, exception.isLocal());
            }
            server.rateLimited = false;
            try (Response response = send(client, server, "/api/v2/galleries", false)) {
                assertEquals(200, response.code());
            }
            assertEquals(2, server.requests.get());
        }
    }

    @Test public void redirectIsCountedBeforeEachNetworkExchange() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = client(clock);
        try (FixtureServer server = new FixtureServer()) {
            for (int count = 0; count < 9; count++) send(client, server, "/api/v2/search", false).close();
            server.redirect = true;
            try {
                send(client, server, "/api/v2/search", false).close();
                fail("Expected local rate limit on redirect");
            } catch (ApiRateLimitException exception) {
                assertEquals(60000, exception.getRetryAfterMillis());
            }
            assertEquals(10, server.requests.get());
        }
    }

    @Test public void invalidPolicyStopsSearchButNotOtherRequests() throws Exception {
        FakeClock clock = new FakeClock();
        OkHttpClient client = new OkHttpClient.Builder().addNetworkInterceptor(new SearchRateLimitInterceptor(
            new ApiRateLimiter(clock), request -> request.url().encodedPath().equals("/api/v2/search"),
            () -> { throw new java.io.IOException("Invalid policy"); })).build();
        try (FixtureServer server = new FixtureServer()) {
            try {
                send(client, server, "/api/v2/search", false).close();
                fail("Expected invalid policy failure");
            } catch (java.io.IOException expected) {
                assertEquals("Invalid policy", expected.getMessage());
            }
            send(client, server, "/api/v2/galleries", false).close();
            assertEquals(1, server.requests.get());
        }
    }
}
