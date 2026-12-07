// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.cache;

import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.theskyc.nreader.settings.ProxyConfiguration;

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
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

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

    @Test public void switchedRequestsUseNewRouteAndOldRequestCanBeCanceled() throws Exception {
        ExecutorService worker = Executors.newFixedThreadPool(2);
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket origin = new ServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.setSoTimeout(5000);
            proxy.setSoTimeout(5000);
            AtomicReference<ProxyConfiguration> configuration =
                new AtomicReference<>(ProxyConfiguration.direct(1L));
            ProxyImageCallFactory factory = new ProxyImageCallFactory(configuration::get);
            Request request = new Request.Builder()
                .url("http://127.0.0.1:" + origin.getLocalPort() + "/image").build();
            Call oldCall = factory.newCall(request);
            Future<Boolean> oldResult = worker.submit(() -> {
                try (Response ignored = oldCall.execute()) {
                    return true;
                } catch (IOException expected) {
                    return false;
                }
            });
            try (Socket oldConnection = origin.accept()) {
                oldConnection.setSoTimeout(5000);
                BufferedReader oldInput = new BufferedReader(new InputStreamReader(
                    oldConnection.getInputStream(), StandardCharsets.US_ASCII));
                assertTrue(oldInput.readLine().startsWith("GET /image "));
                String line;
                while ((line = oldInput.readLine()) != null && !line.isEmpty()) { }

                configuration.set(ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 2L));
                Call newCall = factory.newCall(request);
                Future<Integer> newResult = worker.submit(() -> {
                    try (Response response = newCall.execute()) {
                        return response.code();
                    }
                });
                try (Socket proxyConnection = proxy.accept()) {
                    proxyConnection.setSoTimeout(5000);
                    BufferedReader proxyInput = new BufferedReader(new InputStreamReader(
                        proxyConnection.getInputStream(), StandardCharsets.US_ASCII));
                    assertTrue(proxyInput.readLine().startsWith("GET http://127.0.0.1:"
                        + origin.getLocalPort() + "/image "));
                    while ((line = proxyInput.readLine()) != null && !line.isEmpty()) { }
                    proxyConnection.getOutputStream().write(
                        "HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    assertEquals(200, (int) newResult.get(5, TimeUnit.SECONDS));
                }
                oldCall.cancel();
                assertFalse(oldResult.get(5, TimeUnit.SECONDS));
                assertTrue(oldCall.isCanceled());
                assertFalse(newCall.isCanceled());
            }
        } finally {
            worker.shutdownNow();
        }
    }
}
