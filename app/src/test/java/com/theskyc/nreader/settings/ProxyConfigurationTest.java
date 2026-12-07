// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.net.InetSocketAddress;
import java.net.Proxy;

import okhttp3.OkHttpClient;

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
}
