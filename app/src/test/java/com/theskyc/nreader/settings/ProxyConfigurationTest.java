// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;

public class ProxyConfigurationTest {
    @Test public void defaultModesHaveDistinctRouting() {
        assertNull(ProxyConfiguration.followSystem(0).host);
        assertEquals(Proxy.NO_PROXY, ProxyConfiguration.direct(1).applyTo(new OkHttpClient.Builder()).build().proxy());
        OkHttpClient http = ProxyConfiguration.http("proxy.example", 8080, null, null, 2)
            .applyTo(new OkHttpClient.Builder()).build();
        assertEquals(Proxy.Type.HTTP, http.proxy().type());
        InetSocketAddress address = (InetSocketAddress) http.proxy().address();
        assertEquals("proxy.example", address.getHostString());
        assertEquals(8080, address.getPort());
    }

    @Test public void rejectsUrlAndInvalidPort() {
        assertThrows(IllegalArgumentException.class, () -> ProxyConfiguration.http("http://proxy.example", 8080, null, null, 0));
        assertThrows(IllegalArgumentException.class, () -> ProxyConfiguration.http("proxy.example/path", 8080, null, null, 0));
        assertThrows(IllegalArgumentException.class, () -> ProxyConfiguration.http("proxy.example", 0, null, null, 0));
        assertThrows(IllegalArgumentException.class, () -> ProxyConfiguration.http("proxy.example", 65536, null, null, 0));
    }

    @Test public void requiresCompleteAsciiCredentials() {
        assertThrows(IllegalArgumentException.class, () -> ProxyConfiguration.http("proxy.example", 8080, "user", null, 0));
        assertThrows(IllegalArgumentException.class, () -> ProxyConfiguration.http("proxy.example", 8080, null, "pass", 0));
        assertThrows(IllegalArgumentException.class, () -> ProxyConfiguration.http("proxy.example", 8080, "user:name", "pass", 0));
        assertThrows(IllegalArgumentException.class, () -> ProxyConfiguration.http("proxy.example", 8080, "u\n", "pass", 0));
    }

    @Test public void validationIdentifiesInvalidField() {
        assertEquals(ProxyConfiguration.InvalidField.HOST, assertThrows(ProxyConfiguration.ValidationException.class,
            () -> ProxyConfiguration.http("bad/path", 8080, null, null, 0)).field);
        assertEquals(ProxyConfiguration.InvalidField.PORT, assertThrows(ProxyConfiguration.ValidationException.class,
            () -> ProxyConfiguration.http("proxy.example", 65536, null, null, 0)).field);
        assertEquals(ProxyConfiguration.InvalidField.CREDENTIALS, assertThrows(ProxyConfiguration.ValidationException.class,
            () -> ProxyConfiguration.http("proxy.example", 8080, "user", null, 0)).field);
        assertEquals(ProxyConfiguration.InvalidField.USERNAME, assertThrows(ProxyConfiguration.ValidationException.class,
            () -> ProxyConfiguration.http("proxy.example", 8080, "user:name", "pass", 0)).field);
        assertEquals(ProxyConfiguration.InvalidField.PASSWORD, assertThrows(ProxyConfiguration.ValidationException.class,
            () -> ProxyConfiguration.http("proxy.example", 8080, "user", "p\n", 0)).field);
    }

    @Test public void unavailableConfigurationNeverFallsBackToDirect() throws Exception {
        try (ServerSocket directObserver = new ServerSocket(0)) {
            directObserver.setSoTimeout(300);
            OkHttpClient client = ProxyConfiguration.unavailable(3L)
                .applyTo(new OkHttpClient.Builder())
                .callTimeout(2L, TimeUnit.SECONDS)
                .build();
            Request request = new Request.Builder()
                .url("http://127.0.0.1:" + directObserver.getLocalPort() + "/")
                .build();

            assertThrows(IOException.class, () -> client.newCall(request).execute());
            assertThrows(SocketTimeoutException.class, directObserver::accept);
        }
    }

    @Test public void proxyAuthenticationRespondsToChallenge() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = new ServerSocket(0)) {
            proxy.setSoTimeout(5000);
            Future<Boolean> receivedCredentials = worker.submit(() -> {
                try (Socket first = proxy.accept()) {
                    first.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(first.getInputStream(), StandardCharsets.US_ASCII));
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) { }
                    first.getOutputStream().write(("HTTP/1.1 407 Proxy Authentication Required\r\n"
                        + "Proxy-Authenticate: Basic realm=\"test\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                }
                try (Socket second = proxy.accept()) {
                    second.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(second.getInputStream(), StandardCharsets.US_ASCII));
                    boolean authorized = false;
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.equalsIgnoreCase("Proxy-Authorization: Basic dXNlcjpwYXNz")) authorized = true;
                    }
                    second.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                    return authorized;
                }
            });
            OkHttpClient client = ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "user", "pass", 1L)
                .applyTo(new OkHttpClient.Builder()).callTimeout(5, TimeUnit.SECONDS).build();
            try (okhttp3.Response response = client.newCall(new Request.Builder().url("http://example.invalid/").build()).execute()) {
                assertEquals(200, response.code());
            }
            assertTrue(receivedCredentials.get(5, TimeUnit.SECONDS));
        } finally {
            worker.shutdownNow();
        }
    }

    @Test public void redirectBeforeProxyChallengeStillAuthenticates() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = new ServerSocket(0)) {
            proxy.setSoTimeout(5000);
            Future<Boolean> receivedCredentials = worker.submit(() -> {
                boolean authorized = false;
                for (int attempt = 0; attempt < 3; attempt++) {
                    try (Socket connection = proxy.accept()) {
                        connection.setSoTimeout(5000);
                        BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII));
                        String line;
                        while ((line = input.readLine()) != null && !line.isEmpty()) {
                            if (line.equalsIgnoreCase("Proxy-Authorization: Basic dXNlcjpwYXNz")) authorized = true;
                        }
                        String response = attempt == 0
                            ? "HTTP/1.1 302 Found\r\nLocation: http://example.invalid/redirected\r\n"
                            : attempt == 1 ? "HTTP/1.1 407 Proxy Authentication Required\r\nProxy-Authenticate: Basic realm=\"test\"\r\n"
                            : "HTTP/1.1 200 OK\r\n";
                        connection.getOutputStream().write((response + "Content-Length: 0\r\nConnection: close\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
                    }
                }
                return authorized;
            });
            OkHttpClient client = ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "user", "pass", 1L)
                .applyTo(new OkHttpClient.Builder()).callTimeout(5, TimeUnit.SECONDS).build();
            try (okhttp3.Response response = client.newCall(new Request.Builder().url("http://example.invalid/").build()).execute()) {
                assertEquals(200, response.code());
            }
            assertTrue(receivedCredentials.get(5, TimeUnit.SECONDS));
        } finally {
            worker.shutdownNow();
        }
    }

    @Test public void originAuthenticationChallengeDoesNotSendProxyCredentials() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = new ServerSocket(0)) {
            proxy.setSoTimeout(5000);
            Future<Boolean> credentialsSeen = worker.submit(() -> {
                try (Socket connection = proxy.accept()) {
                    connection.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII));
                    boolean seen = false;
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20)) seen = true;
                    }
                    connection.getOutputStream().write(("HTTP/1.1 401 Unauthorized\r\n"
                        + "WWW-Authenticate: Basic realm=\"origin\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                    return seen;
                }
            });
            OkHttpClient client = ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "user", "pass", 1L)
                .applyTo(new OkHttpClient.Builder()).callTimeout(5, TimeUnit.SECONDS).build();
            try (okhttp3.Response response = client.newCall(new Request.Builder().url("http://example.invalid/").build()).execute()) {
                assertEquals(401, response.code());
            }
            assertFalse(credentialsSeen.get(5, TimeUnit.SECONDS));
            proxy.setSoTimeout(300);
            assertThrows(SocketTimeoutException.class, proxy::accept);
        } finally {
            worker.shutdownNow();
        }
    }

    @Test public void credentialsAreNotSentToAnotherProxyOnDerivedClient() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket configuredProxy = new ServerSocket(0); ServerSocket otherProxy = new ServerSocket(0)) {
            otherProxy.setSoTimeout(5000);
            Future<Boolean> credentialsSeen = worker.submit(() -> {
                try (Socket first = otherProxy.accept()) {
                    first.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(first.getInputStream(), StandardCharsets.US_ASCII));
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20)) return true;
                    }
                    first.getOutputStream().write(("HTTP/1.1 407 Proxy Authentication Required\r\n"
                        + "Proxy-Authenticate: Basic realm=\"other\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                }
                otherProxy.setSoTimeout(1000);
                try (Socket second = otherProxy.accept()) {
                    second.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(second.getInputStream(), StandardCharsets.US_ASCII));
                    boolean seen = false;
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20)) seen = true;
                    }
                    second.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                    return seen;
                } catch (SocketTimeoutException expected) {
                    return false;
                }
            });
            OkHttpClient original = ProxyConfiguration.http("127.0.0.1", configuredProxy.getLocalPort(), "user", "pass", 1L)
                .applyTo(new OkHttpClient.Builder()).callTimeout(5, TimeUnit.SECONDS).build();
            OkHttpClient derived = original.newBuilder().proxy(new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress("127.0.0.1", otherProxy.getLocalPort()))).build();
            try (okhttp3.Response response = derived.newCall(new Request.Builder().url("http://example.invalid/").build()).execute()) {
                assertEquals(407, response.code());
            }
            assertFalse(credentialsSeen.get(5, TimeUnit.SECONDS));
        } finally {
            worker.shutdownNow();
        }
    }

    @Test public void rejectedProxyCredentialsDoNotRetryIndefinitelyOrFallBack() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = new ServerSocket(0); ServerSocket origin = new ServerSocket(0)) {
            proxy.setSoTimeout(5000);
            origin.setSoTimeout(300);
            Future<Integer> requests = worker.submit(() -> {
                int count = 0;
                for (int attempt = 0; attempt < 2; attempt++) {
                    try (Socket connection = proxy.accept()) {
                        connection.setSoTimeout(5000);
                        BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII));
                        String line;
                        while ((line = input.readLine()) != null && !line.isEmpty()) { }
                        count++;
                        connection.getOutputStream().write(("HTTP/1.1 407 Proxy Authentication Required\r\n"
                            + "Proxy-Authenticate: Basic realm=\"test\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
                    }
                }
                return count;
            });
            OkHttpClient client = ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "user", "wrong", 1L)
                .applyTo(new OkHttpClient.Builder()).callTimeout(5, TimeUnit.SECONDS).build();
            try (okhttp3.Response response = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + origin.getLocalPort() + "/").build()).execute()) {
                assertEquals(407, response.code());
            }
            assertEquals(2, (int) requests.get(5, TimeUnit.SECONDS));
            assertThrows(SocketTimeoutException.class, origin::accept);
            proxy.setSoTimeout(300);
            assertThrows(SocketTimeoutException.class, proxy::accept);
        } finally {
            worker.shutdownNow();
        }
    }
}
