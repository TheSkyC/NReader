// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.security.NetworkSecurityPolicy;

import androidx.test.ext.junit.runners.AndroidJUnit4;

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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLSocket;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;

@RunWith(AndroidJUnit4.class)
public class ProxyCredentialIsolationTest {
    @Test public void httpsOriginCannotRequestProxyCredentials() throws Exception {
        assertTunnelIsolation(false);
    }

    @Test public void httpRedirectDoesNotCarryProxyCredentialsIntoHttps() throws Exception {
        assumeTrue(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("localhost"));
        assertTunnelIsolation(true);
    }

    private static void assertTunnelIsolation(boolean redirect) throws Exception {
        HeldCertificate certificate = new HeldCertificate.Builder().addSubjectAlternativeName("localhost").build();
        HandshakeCertificates serverTls = new HandshakeCertificates.Builder().heldCertificate(certificate).build();
        HandshakeCertificates clientTls = new HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate()).build();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = listener()) {
            Future<Integer> observed = executor.submit(() -> {
                if (redirect) {
                    try (Socket socket = proxy.accept()) {
                        assertFalse(hasCredential(readRequest(socket)));
                        respond(socket, "407 Proxy Authentication Required", "Proxy-Authenticate: Basic realm=\"fixture\"\r\nConnection: close\r\n");
                    }
                    try (Socket socket = proxy.accept()) {
                        assertTrue(hasCredential(readRequest(socket)));
                        respond(socket, "302 Found", "Location: https://localhost/\r\nConnection: close\r\n");
                    }
                }
                try (Socket socket = proxy.accept()) {
                    List<String> connect = readRequest(socket);
                    assertTrue(connect.get(0).startsWith("CONNECT localhost:443 "));
                    assertFalse(hasCredential(connect));
                    respond(socket, "407 Proxy Authentication Required", "Proxy-Authenticate: Basic realm=\"fixture\"\r\nConnection: close\r\n");
                }
                try (Socket socket = proxy.accept()) {
                    List<String> connect = readRequest(socket);
                    assertTrue(connect.get(0).startsWith("CONNECT localhost:443 "));
                    assertTrue(hasCredential(connect));
                    respond(socket, "200 Connection Established", "");
                    try (SSLSocket tls = (SSLSocket) serverTls.sslContext().getSocketFactory()
                            .createSocket(socket, "localhost", 443, true)) {
                        tls.setUseClientMode(false);
                        tls.setSoTimeout(5000);
                        tls.startHandshake();
                        int requests = 0;
                        for (int attempt = 0; attempt < 3; attempt++) {
                            List<String> headers = readRequest(tls);
                            if (headers.isEmpty()) break;
                            assertFalse("Proxy credential reached the TLS origin", hasCredential(headers));
                            requests++;
                            respond(tls, "407 Proxy Authentication Required", "Proxy-Authenticate: Basic realm=\"origin\"\r\n");
                        }
                        return requests;
                    }
                }
            });
            OkHttpClient client = configuration(proxy).applyTo(new OkHttpClient.Builder())
                .sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager())
                .callTimeout(10, TimeUnit.SECONDS).build();
            try {
                try (Response response = client.newCall(new Request.Builder()
                        .url((redirect ? "http" : "https") + "://localhost/").build()).execute()) {
                    assertEquals(407, response.code());
                }
            } finally {
                client.connectionPool().evictAll();
            }
            assertEquals(1, (int) observed.get(5, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test public void rejectedConnectCredentialsStopOnSameSocketWithoutDirectFallback() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = listener(); ServerSocket origin = listener()) {
            Future<Integer> observed = executor.submit(() -> {
                try (Socket socket = proxy.accept()) {
                    int requests = 0;
                    for (int attempt = 0; attempt < 3; attempt++) {
                        List<String> headers = readRequest(socket);
                        if (headers.isEmpty()) break;
                        assertEquals(attempt != 0, hasCredential(headers));
                        requests++;
                        respond(socket, "407 Proxy Authentication Required", "Proxy-Authenticate: Basic realm=\"fixture\"\r\n");
                    }
                    return requests;
                }
            });
            OkHttpClient client = configuration(proxy).applyTo(new OkHttpClient.Builder())
                .callTimeout(5, TimeUnit.SECONDS).build();
            assertThrows(IOException.class, () -> client.newCall(new Request.Builder()
                .url("https://127.0.0.1:" + origin.getLocalPort() + "/").build()).execute());
            assertEquals(2, (int) observed.get(5, TimeUnit.SECONDS));
            origin.setSoTimeout(300);
            assertThrows(SocketTimeoutException.class, origin::accept);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test public void unsupportedProxyChallengeNeverReceivesBasicCredentials() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = listener()) {
            Future<Boolean> observed = executor.submit(() -> {
                try (Socket socket = proxy.accept()) {
                    assertFalse(hasCredential(readRequest(socket)));
                    respond(socket, "407 Proxy Authentication Required", "Proxy-Authenticate: Digest realm=\"fixture\"\r\n");
                    return readRequest(socket).isEmpty();
                }
            });
            OkHttpClient client = configuration(proxy).applyTo(new OkHttpClient.Builder()).callTimeout(5, TimeUnit.SECONDS).build();
            assertThrows(IOException.class, () -> client.newCall(new Request.Builder().url("https://example.invalid/").build()).execute());
            assertTrue(observed.get(5, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    private static ProxyConfiguration configuration(ServerSocket proxy) {
        return ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "fixture-user", "fixture-password", 1);
    }

    private static ServerSocket listener() throws IOException {
        ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        socket.setSoTimeout(5000);
        return socket;
    }

    private static List<String> readRequest(Socket socket) throws IOException {
        socket.setSoTimeout(5000);
        BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
        List<String> headers = new ArrayList<>();
        String line;
        while ((line = reader.readLine()) != null && !line.isEmpty()) headers.add(line);
        return headers;
    }

    private static boolean hasCredential(List<String> headers) {
        return headers.stream().anyMatch(line -> line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20));
    }

    private static void respond(Socket socket, String status, String headers) throws IOException {
        socket.getOutputStream().write(("HTTP/1.1 " + status + "\r\n" + headers + "Content-Length: 0\r\n\r\n")
            .getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
    }
}
