// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.os.Bundle;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Call;
import okhttp3.Authenticator;
import okhttp3.CookieJar;
import okhttp3.EventListener;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Opt-in transport check; no external request is made without all fixture arguments. */
@RunWith(AndroidJUnit4.class)
public class ExternalProxyDeviceTest {
    @Test public void suppliedProxyReachesHttpsWithPlatformTrust() throws Exception {
        Bundle arguments = InstrumentationRegistry.getArguments();
        assumeTrue("Supply an explicit external proxy and public HTTPS fixture", arguments.containsKey("externalProxyHost")
            && arguments.containsKey("externalProxyPort") && arguments.containsKey("externalProxyUrl")
            && arguments.containsKey("externalProxyStatus"));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue("Use an isolated benchmark package", context.getPackageName().endsWith(".tagbenchmark"));
        assertFalse("Use a signed-out benchmark package", AuthStore.hasOnlineIdentity(context));
        ProxyConfiguration configuration = ProxyConfiguration.http(arguments.getString("externalProxyHost"),
            Integer.parseInt(arguments.getString("externalProxyPort")), null, null, 0);
        HttpUrl endpoint = HttpUrl.get(arguments.getString("externalProxyUrl"));
        assertTrue("The fixture must use HTTPS", endpoint.isHttps());
        assertTrue("Do not supply endpoint credentials", endpoint.username().isEmpty() && endpoint.password().isEmpty());
        assertTrue("Do not supply sensitive query strings or fragments", endpoint.query() == null && endpoint.fragment() == null);
        int expectedStatus = Integer.parseInt(arguments.getString("externalProxyStatus"));
        assertTrue(expectedStatus >= 200 && expectedStatus <= 299);
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        AtomicInteger observedProxyConnections = new AtomicInteger();
        OkHttpClient client = null;
        try {
            Global.saveProxyConfiguration(context, configuration);
            OkHttpClient.Builder builder = Global.getClient(context).newBuilder();
            builder.interceptors().clear();
            builder.networkInterceptors().clear();
            client = builder
                .cookieJar(CookieJar.NO_COOKIES)
                .authenticator(Authenticator.NONE)
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .callTimeout(20, TimeUnit.SECONDS)
                .eventListener(new EventListener() {
                    @Override public void connectStart(Call call, InetSocketAddress address, Proxy proxy) {
                        assertEquals("An external proxy check must never connect directly", Proxy.Type.HTTP, proxy.type());
                        InetSocketAddress selected = (InetSocketAddress) proxy.address();
                        assertEquals(configuration.host, selected.getHostString());
                        assertEquals(configuration.port, selected.getPort());
                        observedProxyConnections.incrementAndGet();
                    }
                }).build();
            try (Response response = client.newCall(new Request.Builder().url(endpoint).head().build()).execute()) {
                assertEquals("Unexpected HTTPS fixture status", expectedStatus, response.code());
                assertNotNull("Expected a verified TLS handshake", response.handshake());
                assertTrue("Expected the remote TLS certificate chain", !response.handshake().peerCertificates().isEmpty());
                assertTrue("No proxy connection was observed", observedProxyConnections.get() > 0);
            }
        } finally {
            if (client != null) client.connectionPool().evictAll();
            Global.saveProxyConfiguration(context, previous);
        }
    }
}
