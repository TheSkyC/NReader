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
import com.theskyc.nreader.utility.Utility;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Credentials;
import okhttp3.OkHttpClient;
import okhttp3.CookieJar;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;

import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

@RunWith(AndroidJUnit4.class)
public class CommentMutationProxyDeviceTest {
    @Test public void commentListFetchUsesProxyAndReturnsParsedComments() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        String previousMirror = Global.getMirror();
        Method setMirror = Global.class.getDeclaredMethod("setMirror", String.class);
        setMirror.setAccessible(true);
        HeldCertificate certificate = new HeldCertificate.Builder().addSubjectAlternativeName(Utility.ORIGINAL_URL).build();
        HandshakeCertificates serverCertificates = new HandshakeCertificates.Builder().heldCertificate(certificate).build();
        HandshakeCertificates clientCertificates = new HandshakeCertificates.Builder()
            .addTrustedCertificate(certificate.certificate()).build();
        ExecutorService server = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            proxy.setSoTimeout(5000);
            Global.saveProxyConfiguration(context, ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            setMirror.invoke(null, Utility.ORIGINAL_URL);
            OkHttpClient client = Global.getClient(context).newBuilder()
                .cookieJar(CookieJar.NO_COOKIES)
                .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager())
                .build();
            AtomicBoolean businessHeader = new AtomicBoolean();
            Future<String> requestLine = server.submit(() -> {
                try (Socket socket = proxy.accept()) {
                    socket.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                    String connect = input.readLine();
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) { }
                    socket.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                    try (SSLSocket tls = (SSLSocket) serverCertificates.sslContext().getSocketFactory()
                             .createSocket(socket, Utility.ORIGINAL_URL, 443, true)) {
                        tls.setUseClientMode(false);
                        tls.setSoTimeout(5000);
                        tls.startHandshake();
                        BufferedReader request = new BufferedReader(new InputStreamReader(tls.getInputStream(), StandardCharsets.US_ASCII));
                        String originRequest = request.readLine();
                        while ((line = request.readLine()) != null && !line.isEmpty()) {
                            if (line.regionMatches(true, 0, "Authorization:", 0, 14)
                                || line.regionMatches(true, 0, "Cookie:", 0, 7)) businessHeader.set(true);
                        }
                        byte[] body = ("{\"num_pages\":1,\"result\":[{\"id\":7,\"gallery_id\":42,"
                            + "\"post_date\":1,\"body\":\"fixture comment\",\"poster\":{\"id\":5,\"username\":\"fixture\"}}]}")
                            .getBytes(StandardCharsets.UTF_8);
                        tls.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                            + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                        tls.getOutputStream().write(body);
                        return connect + "\n" + originRequest;
                    }
                }
            });
            CountDownLatch completed = new CountDownLatch(1);
            AtomicReference<List<Comment>> comments = new AtomicReference<>();
            AtomicBoolean success = new AtomicBoolean();
            CommentsFetcher.fetch(context, 42, 1, client, (result, pages, succeeded, rateLimit) -> {
                comments.set(result);
                success.set(succeeded && pages == 1);
                completed.countDown();
            });
            assertTrue("Comment list request did not complete", completed.await(10, TimeUnit.SECONDS));
            String[] observed = requestLine.get(5, TimeUnit.SECONDS).split("\\n", 2);
            assertTrue(observed[0].startsWith("CONNECT nhentai.net:443 "));
            assertTrue(observed[1].startsWith("GET /api/v2/galleries/42/comments?page=1&per_page=50 "));
            assertTrue(success.get());
            assertEquals(1, comments.get().size());
            assertEquals(7, comments.get().get(0).getId());
            assertFalse(businessHeader.get());
        } finally {
            server.shutdownNow();
            setMirror.invoke(null, previousMirror);
            Global.saveProxyConfiguration(context, previous);
        }
    }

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
