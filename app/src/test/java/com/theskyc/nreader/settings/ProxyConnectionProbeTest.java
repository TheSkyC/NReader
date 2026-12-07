// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.HttpUrl;

public class ProxyConnectionProbeTest {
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
}
