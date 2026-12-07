// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.cache;

import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import com.theskyc.nreader.settings.ProxyConfiguration;

import org.junit.Test;

import okhttp3.OkHttpClient;

public class ProxyImageCallFactoryTest {
    @Test public void reusesClientUntilConfigurationChanges() {
        ProxyConfiguration first = ProxyConfiguration.http("first.example", 8080, null, null, 1L);
        ProxyConfiguration second = ProxyConfiguration.http("second.example", 8080, null, null, 1L);
        ProxyImageCallFactory factory = new ProxyImageCallFactory(() -> first);

        OkHttpClient firstClient = factory.clientFor(first);
        assertSame(firstClient, factory.clientFor(first));
        OkHttpClient secondClient = factory.clientFor(second);
        assertNotSame(firstClient, secondClient);
        assertNotSame(firstClient.connectionPool(), secondClient.connectionPool());
        assertSame(secondClient, factory.clientFor(second));
    }
}
