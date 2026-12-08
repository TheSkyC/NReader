// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.SocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

import okhttp3.OkHttpClient;
import okhttp3.Call;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;

@RunWith(AndroidJUnit4.class)
public class ProxySwitchDeviceTest {
    @Test public void proxySwitchPreservesSessionCookiesAndLateResponses() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        okhttp3.HttpUrl url = okhttp3.HttpUrl.get("https://proxy-cookie-fixture.invalid/");
        try {
            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            OkHttpClient oldClient = Global.getClient(context);
            okhttp3.Cookie session = new okhttp3.Cookie.Builder().name("session").value("fixture")
                .hostOnlyDomain(url.host()).build();
            oldClient.cookieJar().saveFromResponse(url, Collections.singletonList(session));
            Global.saveProxyConfiguration(context, ProxyConfiguration.http("proxy.invalid", 8080, null, null, 0L));
            OkHttpClient newClient = Global.getClient(context);
            assertNotSame(oldClient.connectionPool(), newClient.connectionPool());
            assertSame(oldClient.cookieJar(), newClient.cookieJar());
            assertTrue(newClient.cookieJar().loadForRequest(url).contains(session));
            okhttp3.Cookie late = new okhttp3.Cookie.Builder().name("late").value("fixture")
                .hostOnlyDomain(url.host()).build();
            oldClient.cookieJar().saveFromResponse(url, Collections.singletonList(late));
            assertTrue(newClient.cookieJar().loadForRequest(url).contains(late));
        } finally {
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void followSystemUsesDefaultProxySelectorAndDirectBypassesIt() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        ProxySelector oldSelector = ProxySelector.getDefault();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket systemProxy = new ServerSocket(0, 1, loopback)) {
            systemProxy.setSoTimeout(5000);
            ProxySelector.setDefault(new ProxySelector() {
                @Override public List<Proxy> select(URI uri) {
                    return Collections.singletonList(new Proxy(Proxy.Type.HTTP,
                        new java.net.InetSocketAddress("127.0.0.1", systemProxy.getLocalPort())));
                }

                @Override public void connectFailed(URI uri, SocketAddress address, IOException exception) { }
            });
            Global.saveProxyConfiguration(context, ProxyConfiguration.followSystem(0L));
            OkHttpClient followSystem = Global.getClient(context);
            Future<String> observed = worker.submit(() -> readAndRespond(systemProxy));
            assertThrows(IOException.class, () -> followSystem.newCall(new Request.Builder()
                .url("https://system-proxy-fixture.invalid/resource").build()).execute());
            assertTrue(observed.get(5, TimeUnit.SECONDS).startsWith(
                "CONNECT system-proxy-fixture.invalid:443 "));

            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            OkHttpClient direct = Global.getClient(context);
            assertEquals(java.net.Proxy.NO_PROXY, direct.proxy());
            Request directRequest = new Request.Builder().url("https://system-proxy-fixture.invalid/resource").build();
            try {
                direct.newCall(directRequest).execute().close();
                throw new AssertionError("Direct mode unexpectedly reached the system proxy");
            } catch (IOException expected) { }
            systemProxy.setSoTimeout(500);
            assertThrows(SocketTimeoutException.class, systemProxy::accept);
        } finally {
            worker.shutdownNow();
            Global.saveProxyConfiguration(context, previous);
            ProxySelector.setDefault(oldSelector);
        }
    }

    private static String readAndRespond(ServerSocket proxy) throws Exception {
        try (Socket socket = proxy.accept()) {
            socket.setSoTimeout(5000);
            BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            String firstLine = input.readLine();
            String line;
            while ((line = input.readLine()) != null && !line.isEmpty()) { }
            socket.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                .getBytes(StandardCharsets.US_ASCII));
            return firstLine;
        }
    }

    @Test public void accountInitializationFailureDoesNotUndoSavedProxy() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        assertNull(AccountRuntime.repository());
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        boolean[] accountAccessed = { false };
        ProxyConfiguration.Mode[] modeDuringAccountSetup = { null };
        OkHttpClient[] clientDuringAccountSetup = { null };
        try {
            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            OkHttpClient oldClient = Global.getClient(context);
            Context failingContext = new ContextWrapper(context) {
                @Override public Context getApplicationContext() { return this; }

                @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                    if ("Auth".equals(name)) {
                        accountAccessed[0] = true;
                        modeDuringAccountSetup[0] = Global.getProxyConfiguration(context).mode;
                        clientDuringAccountSetup[0] = Global.getClient(context);
                        throw new IllegalStateException("Account setup failed");
                    }
                    return super.getSharedPreferences(name, mode);
                }
            };

            Global.saveProxyConfiguration(failingContext,
                ProxyConfiguration.http("proxy.invalid", 8080, null, null, 0L));
            assertTrue(accountAccessed[0]);
            ProxyConfiguration active = Global.getProxyConfiguration(context);
            assertEquals(ProxyConfiguration.Mode.HTTP, active.mode);
            assertEquals("proxy.invalid", active.host);
            assertNotSame(oldClient, Global.getClient(context));
            assertEquals(ProxyConfiguration.Mode.HTTP, modeDuringAccountSetup[0]);
            assertSame(Global.getClient(context), clientDuringAccountSetup[0]);
            ProxyConfiguration stored = new ProxyStore(context).load();
            assertEquals(active.mode, stored.mode);
            assertEquals(active.host, stored.host);
            assertEquals(active.version, stored.version);
        } finally {
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void clientPreparationFailurePreservesStoredAndActiveProxy() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        try {
            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            ProxyConfiguration active = Global.getProxyConfiguration(context);
            OkHttpClient activeClient = Global.getClient(context);
            Context failingContext = new ContextWrapper(context) {
                @Override public Context getApplicationContext() { return this; }

                @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                    if ("Login".equals(name)) throw new IllegalStateException("Client setup failed");
                    return super.getSharedPreferences(name, mode);
                }
            };

            assertThrows(IllegalStateException.class, () -> Global.saveProxyConfiguration(failingContext,
                ProxyConfiguration.http("proxy.invalid", 8080, null, null, 0L)));
            assertSame(active, Global.getProxyConfiguration(context));
            assertSame(activeClient, Global.getClient(context));
            ProxyConfiguration stored = new ProxyStore(context).load();
            assertEquals(ProxyConfiguration.Mode.DIRECT, stored.mode);
            assertEquals(active.version, stored.version);
        } finally {
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void newClientUsesNewRouteWhilePreviousClientKeepsItsRoute() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        ExecutorService worker = Executors.newFixedThreadPool(4);
        CountDownLatch directReceived = new CountDownLatch(1);
        CountDownLatch releaseDirect = new CountDownLatch(1);
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        HeldCertificate certificate = new HeldCertificate.Builder()
            .addSubjectAlternativeName("127.0.0.1").build();
        HandshakeCertificates serverCertificates = new HandshakeCertificates.Builder()
            .heldCertificate(certificate).build();
        HandshakeCertificates clientCertificates = new HandshakeCertificates.Builder()
            .addTrustedCertificate(certificate.certificate()).build();
        try (SSLServerSocket origin = (SSLServerSocket) serverCertificates.sslContext()
                 .getServerSocketFactory().createServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.setSoTimeout(5000);
            proxy.setSoTimeout(5000);
            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            Global.client = Global.getClient(context).newBuilder()
                .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager()).build();
            OkHttpClient oldClient = Global.getClient(context);
            String destination = "https://127.0.0.1:" + origin.getLocalPort() + "/proxy-switch";
            Call oldCall = oldClient.newCall(new Request.Builder().url(destination).build());
            Future<String> directRequest = worker.submit(() -> respondTls(origin, directReceived, releaseDirect));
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

            Future<String> proxyRequest = worker.submit(() -> rejectTunnel(proxy));
            assertThrows(IOException.class, () -> newClient.newCall(new Request.Builder().url(destination).build()).execute());
            releaseDirect.countDown();
            assertEquals(200, (int) oldResponse.get(5, TimeUnit.SECONDS));
            assertTrue(directRequest.get(5, TimeUnit.SECONDS).startsWith("GET /proxy-switch "));
            assertTrue(proxyRequest.get(5, TimeUnit.SECONDS).startsWith("CONNECT 127.0.0.1:"));
        } finally {
            releaseDirect.countDown();
            worker.shutdownNow();
            Global.saveProxyConfiguration(context, previous);
        }
    }

    private static String respond(ServerSocket listener, CountDownLatch received, CountDownLatch release) throws Exception {
        try (Socket socket = listener.accept()) { return respond(socket, received, release); }
    }

    private static String respond(Socket socket, CountDownLatch received, CountDownLatch release) throws Exception {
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

    private static String respondTls(SSLServerSocket listener, CountDownLatch received,
                                     CountDownLatch release) throws Exception {
        try (SSLSocket socket = (SSLSocket) listener.accept()) {
            socket.setSoTimeout(5000);
            socket.startHandshake();
            return respond(socket, received, release);
        }
    }

    private static String rejectTunnel(ServerSocket proxy) throws Exception {
        try (Socket downstream = proxy.accept()) {
            downstream.setSoTimeout(5000);
            InputStream input = downstream.getInputStream();
            String requestLine = readAsciiLine(input);
            String line;
            while ((line = readAsciiLine(input)) != null && !line.isEmpty()) { }
            downstream.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                .getBytes(StandardCharsets.US_ASCII));
            return requestLine;
        }
    }

    private static String readAsciiLine(InputStream input) throws IOException {
        StringBuilder line = new StringBuilder();
        int value;
        while ((value = input.read()) != -1) {
            if (value == '\n') {
                int length = line.length();
                if (length > 0 && line.charAt(length - 1) == '\r') line.setLength(length - 1);
                return line.toString();
            }
            line.append((char) value);
        }
        return line.length() == 0 ? null : line.toString();
    }
}
