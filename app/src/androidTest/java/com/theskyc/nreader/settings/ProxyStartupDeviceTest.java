// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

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
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;

@RunWith(AndroidJUnit4.class)
public class ProxyStartupDeviceTest {
    @Test public void firstClientLoadsStoredRouteAndUninitializedClientsFailClosed() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        java.lang.reflect.Field initialized = Global.class.getDeclaredField("proxyInitialized");
        initialized.setAccessible(true);
        assumeFalse("Run this test in a fresh instrumentation process", initialized.getBoolean(null));
        ProxyStore store = new ProxyStore(context);
        ProxyConfiguration previous = store.load();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket origin = new ServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.setSoTimeout(300);
            proxy.setSoTimeout(5000);
            store.save(ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 42));
            String url = "https://127.0.0.1:" + origin.getLocalPort() + "/startup";
            OkHttpClient early = Global.applyProxy(new OkHttpClient.Builder()).callTimeout(2, TimeUnit.SECONDS).build();
            IOException earlyFailure = assertThrows(IOException.class,
                () -> early.newCall(new Request.Builder().url(url).build()).execute());
            assertEquals("Proxy configuration unavailable", earlyFailure.getMessage());
            assertThrows(SocketTimeoutException.class, origin::accept);

            OkHttpClient client = Global.getClient(context);
            assertEquals(proxy.getLocalPort(), ((java.net.InetSocketAddress) client.proxy().address()).getPort());
            okhttp3.Call call = client.newCall(new Request.Builder().url(url).build());
            call.enqueue(new okhttp3.Callback() {
                @Override public void onFailure(okhttp3.Call ignored, IOException exception) { }
                @Override public void onResponse(okhttp3.Call ignored, okhttp3.Response response) { response.close(); }
            });
            try (Socket connection = proxy.accept()) {
                connection.setSoTimeout(5000);
                BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII));
                assertTrue(input.readLine().startsWith("CONNECT 127.0.0.1:" + origin.getLocalPort() + " "));
                call.cancel();
            }
            assertThrows(SocketTimeoutException.class, origin::accept);
        } finally {
            store.save(previous);
        }
    }
}
