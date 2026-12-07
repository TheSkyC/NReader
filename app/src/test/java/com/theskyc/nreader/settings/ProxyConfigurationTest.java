// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.io.IOException;
import java.net.SocketTimeoutException;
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
}
