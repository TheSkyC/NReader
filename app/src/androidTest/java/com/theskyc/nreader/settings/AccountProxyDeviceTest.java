// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.theskyc.nreader.loginapi.User;
import com.theskyc.nreader.utility.Utility;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SSLServerSocket;

import okhttp3.Credentials;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;

@RunWith(AndroidJUnit4.class)
public class AccountProxyDeviceTest {
    @Test public void profileRequestKeepsAccountCredentialsInsideTlsTunnel() throws Exception {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(target.getPackageName().endsWith(".tagbenchmark"));
        assertNull(AccountRuntime.repository());
        String prefix = "proxy-account-test-" + UUID.randomUUID() + "-";
        Context context = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences(prefix + name, mode);
            }
        };
        ProxyConfiguration previous = Global.getProxyConfiguration(target);
        String previousMirror = Global.getMirror();
        Method setMirror = Global.class.getDeclaredMethod("setMirror", String.class);
        setMirror.setAccessible(true);
        HeldCertificate certificate = new HeldCertificate.Builder().addSubjectAlternativeName(Utility.ORIGINAL_URL).build();
        HandshakeCertificates serverCertificates = new HandshakeCertificates.Builder().heldCertificate(certificate).build();
        HandshakeCertificates clientCertificates = new HandshakeCertificates.Builder()
            .addTrustedCertificate(certificate.certificate()).build();
        ExecutorService server = Executors.newCachedThreadPool();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (SSLServerSocket origin = (SSLServerSocket) serverCertificates.sslContext()
                 .getServerSocketFactory().createServerSocket();
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.bind(new InetSocketAddress(loopback, 0));
            origin.setSoTimeout(10000);
            proxy.setSoTimeout(10000);
            setMirror.invoke(null, Utility.ORIGINAL_URL);
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "proxy-user", "proxy-pass", 0L));
            Global.client = Global.getClient(context).newBuilder()
                .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager()).build();
            AuthStore.saveApiKey(context, "fixture-api-key", true);

            AtomicBoolean originSawAccount = new AtomicBoolean();
            AtomicBoolean originSawProxy = new AtomicBoolean();
            Future<String> originRequest = server.submit(() -> {
                try (Socket socket = origin.accept()) {
                    socket.setSoTimeout(10000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                    String request = input.readLine();
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.equals("Authorization: Key fixture-api-key")) originSawAccount.set(true);
                        if (line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20)) originSawProxy.set(true);
                    }
                    byte[] body = "{\"id\":1,\"username\":\"fixture\"}".getBytes(StandardCharsets.UTF_8);
                    socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                        + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().write(body);
                    return request;
                }
            });
            AtomicBoolean proxySawAccount = new AtomicBoolean();
            AtomicBoolean proxySawCredential = new AtomicBoolean();
            Future<String> proxyRequest = server.submit(() -> {
                try (Socket downstream = proxy.accept()) {
                    downstream.setSoTimeout(10000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(downstream.getInputStream(), StandardCharsets.US_ASCII));
                    String request = input.readLine();
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.regionMatches(true, 0, "Authorization:", 0, 14)) proxySawAccount.set(true);
                        if (line.equals("Proxy-Authorization: " + Credentials.basic("proxy-user", "proxy-pass")))
                            proxySawCredential.set(true);
                    }
                    try (Socket upstream = new Socket(loopback, origin.getLocalPort())) {
                        upstream.setSoTimeout(10000);
                        downstream.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                        downstream.getOutputStream().flush();
                        server.submit(() -> {
                            try { copy(downstream.getInputStream(), upstream.getOutputStream()); }
                            catch (IOException ignored) { }
                        });
                        copy(upstream.getInputStream(), downstream.getOutputStream());
                    }
                    return request;
                }
            });
            CountDownLatch completed = new CountDownLatch(1);
            AtomicReference<User> result = new AtomicReference<>();
            User.createUser(context, user -> { result.set(user); completed.countDown(); });
            assertTrue("Account profile did not complete", completed.await(15, TimeUnit.SECONDS));
            assertEquals(1, result.get().getId());
            assertTrue(proxyRequest.get(10, TimeUnit.SECONDS).startsWith("CONNECT " + Utility.ORIGINAL_URL + ":443 "));
            assertTrue(originRequest.get(10, TimeUnit.SECONDS).startsWith("GET /api/v2/user "));
            assertTrue(proxySawCredential.get());
            assertFalse(proxySawAccount.get());
            assertTrue(originSawAccount.get());
            assertFalse(originSawProxy.get());
        } finally {
            AuthStore.clear(context);
            Global.saveProxyConfiguration(context, previous);
            setMirror.invoke(null, previousMirror);
            server.shutdownNow();
            target.deleteSharedPreferences(prefix + "Auth");
            target.deleteSharedPreferences(prefix + "Login");
        }
    }

    private static void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            output.write(buffer, 0, count);
            output.flush();
        }
    }
}
