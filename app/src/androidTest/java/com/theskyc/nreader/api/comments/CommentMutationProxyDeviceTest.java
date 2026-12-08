// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.comments;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.ProxyConfiguration;

import org.junit.Test;
import org.junit.runner.RunWith;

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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Credentials;
import okhttp3.OkHttpClient;

@RunWith(AndroidJUnit4.class)
public class CommentMutationProxyDeviceTest {
    @Test public void commentMutationUsesAuthenticatedProxyWithoutSendingBusinessHeadersToIt() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        OkHttpClient previousClient = Global.client;
        ExecutorService server = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            proxy.setSoTimeout(5000);
            ProxyConfiguration configuration = ProxyConfiguration.http(
                "127.0.0.1", proxy.getLocalPort(), "proxy-user", "proxy-pass", 0L);
            Global.saveProxyConfiguration(context, configuration);
            Global.client = configuration.applyTo(new OkHttpClient.Builder()).build();
            assertNotNull(Global.client.proxy());
            AtomicInteger connections = new AtomicInteger();
            AtomicBoolean proxyCredential = new AtomicBoolean();
            AtomicBoolean businessHeader = new AtomicBoolean();
            Future<String> observed = server.submit(() -> {
                String secondRequestLine;
                for (int attempt = 0; attempt < 2; attempt++) {
                    try (Socket socket = proxy.accept()) {
                        socket.setSoTimeout(5000);
                        int requestNumber = connections.incrementAndGet();
                        BufferedReader input = new BufferedReader(new InputStreamReader(
                            socket.getInputStream(), StandardCharsets.US_ASCII));
                        String requestLine = input.readLine();
                        if (requestNumber == 2) secondRequestLine = requestLine;
                        else secondRequestLine = null;
                        String line;
                        while ((line = input.readLine()) != null && !line.isEmpty()) {
                            if (line.equals("Proxy-Authorization: " + Credentials.basic("proxy-user", "proxy-pass")))
                                proxyCredential.set(true);
                            if (line.regionMatches(true, 0, "Authorization:", 0, 14)
                                || line.regionMatches(true, 0, "Cookie:", 0, 7)) businessHeader.set(true);
                        }
                        String response = requestNumber == 1
                            ? "HTTP/1.1 407 Proxy Authentication Required\r\n"
                                + "Proxy-Authenticate: Basic realm=\"fixture\"\r\n"
                                + "Content-Length: 0\r\nConnection: close\r\n\r\n"
                            : "HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
                        socket.getOutputStream().write(response.getBytes(StandardCharsets.US_ASCII));
                        if (requestNumber == 2) return secondRequestLine;
                    }
                }
                throw new AssertionError("Expected authenticated proxy retry");
            });

            Global.client = Global.getClient(context);
            CommentMutationClient mutation = new CommentMutationClient(context, "fixture-account", 1, () -> true);
            assertThrows(IOException.class, () -> mutation.publish(42, "This is a fixture comment", "captcha",
                "challenge", "nonce", "fixture-agent", "cf_clearance=fixture-cookie"));
            assertTrue(observed.get(5, TimeUnit.SECONDS).startsWith("CONNECT nhentai.net:443 "));
            assertEquals(2, connections.get());
            assertTrue(proxyCredential.get());
            assertFalse(businessHeader.get());
        } finally {
            server.shutdownNow();
            Global.client = previousClient;
            Global.saveProxyConfiguration(context, previous);
        }
    }
}
