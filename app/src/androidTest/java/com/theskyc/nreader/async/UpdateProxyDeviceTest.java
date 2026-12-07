// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async;

import static org.junit.Assert.assertEquals;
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
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

@RunWith(AndroidJUnit4.class)
public class UpdateProxyDeviceTest {
    @Test public void updateRequestsCaptureCurrentRouteWithoutDirectFallback() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket origin = new ServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.setSoTimeout(5000);
            proxy.setSoTimeout(5000);
            OkHttpClient base = new OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build();
            String url = "http://127.0.0.1:" + origin.getLocalPort() + "/releases";
            Request request = new Request.Builder().url(url).build();

            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            Future<String> direct = worker.submit(() -> respond(origin));
            try (Response response = UpdateRequestClient.newCall(context, base, request).execute()) {
                assertEquals(200, response.code());
            }
            assertTrue(direct.get(5, TimeUnit.SECONDS).startsWith("GET /releases "));

            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            Future<String> routed = worker.submit(() -> respond(proxy));
            try (Response response = UpdateRequestClient.newCall(context, base, request).execute()) {
                assertEquals(200, response.code());
            }
            assertTrue(routed.get(5, TimeUnit.SECONDS).startsWith("GET " + url + " "));

            proxy.close();
            origin.setSoTimeout(500);
            assertThrows(IOException.class, () -> UpdateRequestClient.newCall(context, base, request).execute());
            assertThrows(SocketTimeoutException.class, origin::accept);
        } finally {
            worker.shutdownNow();
            Global.saveProxyConfiguration(context, previous);
        }
    }

    private static String respond(ServerSocket listener) throws Exception {
        try (Socket socket = listener.accept()) {
            socket.setSoTimeout(5000);
            BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            String requestLine = input.readLine();
            String line;
            while ((line = input.readLine()) != null && !line.isEmpty()) { }
            socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                .getBytes(StandardCharsets.US_ASCII));
            return requestLine;
        }
    }
}
