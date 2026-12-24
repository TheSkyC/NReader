// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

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

import okhttp3.Call;
import okhttp3.HttpUrl;

@RunWith(AndroidJUnit4.class)
public class ProxyAuthenticationDeviceTest {
    @Test public void configuredProxyReceivesAuthenticationForHttpsConnect() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            proxy.setSoTimeout(5000);
            Future<Boolean> authorized = worker.submit(() -> {
                try (Socket first = proxy.accept()) {
                    first.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(first.getInputStream(), StandardCharsets.US_ASCII));
                    assertTrue(input.readLine().startsWith("CONNECT example.invalid:443 "));
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) { }
                    first.getOutputStream().write(("HTTP/1.1 407 Proxy Authentication Required\r\n"
                        + "Proxy-Authenticate: Basic realm=\"fixture\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                }
                try (Socket second = proxy.accept()) {
                    second.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(second.getInputStream(), StandardCharsets.US_ASCII));
                    boolean seen = false;
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.equalsIgnoreCase("Proxy-Authorization: Basic dXNlcjpwYXNz")) seen = true;
                    }
                    second.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                    return seen;
                }
            });
            ProxyConfiguration draft = ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "user", "pass", 1);
            Call call = ProxyConnectionProbe.newCall(draft, HttpUrl.get("https://example.invalid/"));
            assertThrows(IOException.class, call::execute);
            assertTrue(authorized.get(5, TimeUnit.SECONDS));
        } finally {
            worker.shutdownNow();
        }
    }
}
