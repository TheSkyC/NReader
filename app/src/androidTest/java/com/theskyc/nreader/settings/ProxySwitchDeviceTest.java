// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Call;
import okhttp3.Request;
import okhttp3.Response;

@RunWith(AndroidJUnit4.class)
public class ProxySwitchDeviceTest {
    @Test public void newClientUsesNewRouteWhilePreviousClientKeepsItsRoute() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        ExecutorService worker = Executors.newFixedThreadPool(3);
        CountDownLatch directReceived = new CountDownLatch(1);
        CountDownLatch releaseDirect = new CountDownLatch(1);
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket origin = new ServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.setSoTimeout(5000);
            proxy.setSoTimeout(5000);
            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            OkHttpClient oldClient = Global.getClient(context);
            String destination = "http://127.0.0.1:" + origin.getLocalPort() + "/proxy-switch";
            Call oldCall = oldClient.newCall(new Request.Builder().url(destination).build());
            Future<String> directRequest = worker.submit(() -> respond(origin, directReceived, releaseDirect));
            Future<Integer> oldResponse = worker.submit(() -> {
                try (Response response = oldCall.execute()) {
                    return response.code();
                }
            });
            assertTrue("The original request did not reach the origin", directReceived.await(5, TimeUnit.SECONDS));
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            OkHttpClient newClient = Global.getClient(context);
            assertNotSame(oldClient, newClient);
            assertNotSame(oldClient.connectionPool(), newClient.connectionPool());

            Future<String> proxyRequest = worker.submit(() -> respond(proxy, null, null));
            try (Response response = newClient.newCall(new Request.Builder().url(destination).build()).execute()) {
                assertEquals(200, response.code());
            }
            releaseDirect.countDown();
            assertEquals(200, (int) oldResponse.get(5, TimeUnit.SECONDS));
            assertTrue(directRequest.get(5, TimeUnit.SECONDS).startsWith("GET /proxy-switch "));
            assertTrue(proxyRequest.get(5, TimeUnit.SECONDS).startsWith("GET " + destination + " "));
        } finally {
            releaseDirect.countDown();
            worker.shutdownNow();
            Global.saveProxyConfiguration(context, previous);
        }
    }

    private static String respond(ServerSocket listener, CountDownLatch received, CountDownLatch release) throws Exception {
        try (Socket socket = listener.accept()) {
            socket.setSoTimeout(5000);
            BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            String requestLine = input.readLine();
            String line;
            while ((line = input.readLine()) != null && !line.isEmpty()) { }
            if (received != null) received.countDown();
            if (release != null && !release.await(10, TimeUnit.SECONDS)) throw new AssertionError("Response was not released");
            socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                .getBytes(StandardCharsets.US_ASCII));
            return requestLine;
        }
    }
}
