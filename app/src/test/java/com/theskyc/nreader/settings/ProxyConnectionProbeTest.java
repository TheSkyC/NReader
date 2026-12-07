// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.HttpUrl;

public class ProxyConnectionProbeTest {
    @Test public void classifiesWrappedNetworkFailuresWithoutUsingMessages() {
        assertEquals(ProxyConnectionProbe.Failure.DNS, ProxyConnectionProbe.classifyFailure(
            new IOException("network error", new java.net.UnknownHostException())));
        assertEquals(ProxyConnectionProbe.Failure.TLS, ProxyConnectionProbe.classifyFailure(
            new IOException("network error", new javax.net.ssl.SSLException("handshake"))));
        assertEquals(ProxyConnectionProbe.Failure.CONNECT, ProxyConnectionProbe.classifyFailure(
            new IOException("network error", new java.net.ConnectException())));
        assertEquals(ProxyConnectionProbe.Failure.TIMEOUT, ProxyConnectionProbe.classifyFailure(
            new IOException("network error", new SocketTimeoutException())));
        assertEquals(ProxyConnectionProbe.Failure.OTHER, ProxyConnectionProbe.classifyFailure(
            new IOException("Failed to authenticate with proxy")));
    }

    @Test public void rejectsUnsafeEndpoints() {
        ProxyConfiguration draft = ProxyConfiguration.direct(1);
        assertThrows(IllegalArgumentException.class, () -> ProxyConnectionProbe.newCall(draft,
            HttpUrl.get("http://example.invalid/")));
        assertThrows(IllegalArgumentException.class, () -> ProxyConnectionProbe.newCall(draft,
            HttpUrl.get("https://user:password@example.invalid/")));
        assertThrows(IllegalArgumentException.class, () -> ProxyConnectionProbe.newCall(draft,
            HttpUrl.get("https://example.invalid/#fragment")));
    }

    @Test public void draftUsesProxyAndCancellationStopsTheRequest() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            proxy.setSoTimeout(5000);
            ProxyConfiguration draft = ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 7);
            Call call = ProxyConnectionProbe.newCall(draft, HttpUrl.get("https://example.invalid/check"));
            Future<Boolean> completed = worker.submit(() -> {
                try (okhttp3.Response ignored = call.execute()) {
                    return true;
                } catch (IOException expected) {
                    return false;
                }
            });
            try (Socket connection = proxy.accept()) {
                connection.setSoTimeout(5000);
                BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII));
                assertTrue(input.readLine().startsWith("CONNECT example.invalid:443 "));
                String line;
                while ((line = input.readLine()) != null && !line.isEmpty()) {
                    assertFalse(line.regionMatches(true, 0, "Cookie:", 0, 7));
                    assertFalse(line.regionMatches(true, 0, "Authorization:", 0, 14));
                    assertFalse(line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20));
                }
                call.cancel();
                assertFalse(completed.get(5, TimeUnit.SECONDS));
                assertTrue(call.isCanceled());
            }
        } finally {
            worker.shutdownNow();
        }
    }

    @Test public void unavailableDraftFailsClosed() throws Exception {
        Call call = ProxyConnectionProbe.newCall(ProxyConfiguration.unavailable(1),
            HttpUrl.get("https://example.invalid/"));
        assertThrows(IOException.class, call::execute);
    }

    @Test public void authenticatedDraftUsesOnlyConfiguredProxy() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket proxy = new ServerSocket(0, 1, loopback);
             ServerSocket origin = new ServerSocket(0, 1, loopback)) {
            proxy.setSoTimeout(5000);
            origin.setSoTimeout(300);
            Future<Boolean> authenticated = worker.submit(() -> {
                try (Socket first = proxy.accept()) {
                    first.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(first.getInputStream(), StandardCharsets.US_ASCII));
                    if (!input.readLine().startsWith("CONNECT 127.0.0.1:" + origin.getLocalPort() + " ")) return false;
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20)
                            && !line.equalsIgnoreCase("Proxy-Authorization: Basic dXNlcjpwYXNz")) return false;
                        if (line.regionMatches(true, 0, "Cookie:", 0, 7)
                            || line.regionMatches(true, 0, "Authorization:", 0, 14)) return false;
                    }
                    first.getOutputStream().write(("HTTP/1.1 407 Proxy Authentication Required\r\n"
                        + "Proxy-Authenticate: Basic realm=\"test\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                }
                try (Socket second = proxy.accept()) {
                    second.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(second.getInputStream(), StandardCharsets.US_ASCII));
                    if (!input.readLine().startsWith("CONNECT 127.0.0.1:" + origin.getLocalPort() + " ")) return false;
                    boolean hasCredentials = false;
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.equalsIgnoreCase("Proxy-Authorization: Basic dXNlcjpwYXNz")) hasCredentials = true;
                        if (line.regionMatches(true, 0, "Cookie:", 0, 7)
                            || line.regionMatches(true, 0, "Authorization:", 0, 14)) return false;
                    }
                    second.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                    return hasCredentials;
                }
            });
            ProxyConfiguration draft = ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "user", "pass", 7);
            Call call = ProxyConnectionProbe.newCall(draft,
                HttpUrl.get("https://127.0.0.1:" + origin.getLocalPort() + "/check"));
            assertThrows(IOException.class, call::execute);
            assertTrue(authenticated.get(5, TimeUnit.SECONDS));
            assertThrows(SocketTimeoutException.class, origin::accept);
        } finally {
            worker.shutdownNow();
        }
    }
}
