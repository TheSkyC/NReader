// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.Provider;
import java.security.Security;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Response;

public class ProxyConnectionProbeTest {
    @Test public void isolatedProbeCompletesTrustedHttpsRequest() throws Exception {
        Path directory = Files.createTempDirectory("nreader-proxy-tls-");
        Path storePath = directory.resolve("fixture.p12");
        Path outputPath = directory.resolve("keytool.log");
        char[] password = "test-only".toCharArray();
        ExecutorService worker = Executors.newCachedThreadPool();
        Provider conscrypt = Security.getProvider("Conscrypt");
        int conscryptPosition = Arrays.asList(Security.getProviders()).indexOf(conscrypt) + 1;
        try {
            // SunJSSE also resolves algorithm parameters through the registered providers.
            if (conscrypt != null) Security.removeProvider(conscrypt.getName());
            Path keytool = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool");
            Process process = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "fixture",
                "-keyalg", "RSA", "-storetype", "PKCS12", "-keystore", storePath.toString(),
                "-storepass", "test-only", "-keypass", "test-only", "-dname", "CN=localhost",
                "-ext", "SAN=dns:localhost", "-validity", "1", "-noprompt")
                .redirectErrorStream(true).redirectOutput(outputPath.toFile()).start();
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new AssertionError("Test certificate generation timed out");
            }
            assertEquals(0, process.exitValue());

            KeyStore store = KeyStore.getInstance("PKCS12");
            try (InputStream input = Files.newInputStream(storePath)) { store.load(input, password); }
            KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keys.init(store, password);
            TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trust.init(store);
            X509TrustManager trustManager = (X509TrustManager) trust.getTrustManagers()[0];
            SSLContext serverContext = SSLContext.getInstance("TLS", "SunJSSE");
            serverContext.init(keys.getKeyManagers(), null, null);
            SSLContext clientContext = SSLContext.getInstance("TLS", "SunJSSE");
            clientContext.init(null, new javax.net.ssl.TrustManager[] { trustManager }, null);

            try (SSLServerSocket server = (SSLServerSocket) serverContext.getServerSocketFactory()
                .createServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                server.setSoTimeout(5000);
                Future<Boolean> received = worker.submit(() -> {
                    try (SSLSocket socket = (SSLSocket) server.accept()) {
                        socket.setSoTimeout(5000);
                        BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                        if (!input.readLine().startsWith("GET /check ")) return false;
                        String line;
                        while ((line = input.readLine()) != null && !line.isEmpty()) {
                            if (line.regionMatches(true, 0, "Cookie:", 0, 7)
                                || line.regionMatches(true, 0, "Authorization:", 0, 14)
                                || line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20)) return false;
                        }
                        socket.getOutputStream().write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                        return true;
                    }
                });
                OkHttpClient.Builder builder = new OkHttpClient.Builder()
                    .sslSocketFactory(clientContext.getSocketFactory(), trustManager);
                Call call = ProxyConnectionProbe.newCall(ProxyConfiguration.direct(1),
                    HttpUrl.get("https://localhost:" + server.getLocalPort() + "/check"), builder);
                try (Response response = call.execute()) { assertEquals(204, response.code()); }
                assertTrue(received.get(5, TimeUnit.SECONDS));
            }
            try (SSLServerSocket origin = (SSLServerSocket) serverContext.getServerSocketFactory()
                    .createServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
                 ServerSocket proxy = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))) {
                proxy.setSoTimeout(5000);
                origin.setSoTimeout(5000);
                Future<Boolean> received = worker.submit(() -> {
                    try (SSLSocket tls = (SSLSocket) origin.accept()) {
                        tls.setSoTimeout(5000);
                        BufferedReader request = new BufferedReader(new InputStreamReader(tls.getInputStream(), StandardCharsets.US_ASCII));
                        if (!request.readLine().startsWith("GET /check ")) return false;
                        String line;
                        while ((line = request.readLine()) != null && !line.isEmpty()) {
                            if (line.regionMatches(true, 0, "Cookie:", 0, 7)
                                || line.regionMatches(true, 0, "Authorization:", 0, 14)
                                || line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20)) return false;
                        }
                        tls.getOutputStream().write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                        tls.getOutputStream().flush();
                        return true;
                    }
                });
                Future<Boolean> forwarded = worker.submit(() -> {
                    try (Socket first = proxy.accept()) {
                        first.setSoTimeout(5000);
                        BufferedReader input = new BufferedReader(new InputStreamReader(first.getInputStream(), StandardCharsets.US_ASCII));
                        if (!input.readLine().startsWith("CONNECT localhost:" + origin.getLocalPort() + " ")) return false;
                        String line;
                        while ((line = input.readLine()) != null && !line.isEmpty()) { }
                        first.getOutputStream().write(("HTTP/1.1 407 Proxy Authentication Required\r\n"
                            + "Proxy-Authenticate: Basic realm=\"test\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
                    }
                    try (Socket connection = proxy.accept()) {
                        connection.setSoTimeout(5000);
                        BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII));
                        if (!input.readLine().startsWith("CONNECT localhost:" + origin.getLocalPort() + " ")) return false;
                        boolean authorized = false;
                        String line;
                        while ((line = input.readLine()) != null && !line.isEmpty()) {
                            if (line.equalsIgnoreCase("Proxy-Authorization: Basic dXNlcjpwYXNz")) authorized = true;
                        }
                        if (!authorized) return false;
                        try (Socket upstream = new Socket("127.0.0.1", origin.getLocalPort())) {
                            upstream.setSoTimeout(5000);
                            connection.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n"
                                .getBytes(StandardCharsets.US_ASCII));
                            connection.getOutputStream().flush();
                            Future<?> upload = worker.submit(() -> {
                                try {
                                    connection.getInputStream().transferTo(upstream.getOutputStream());
                                    upstream.shutdownOutput();
                                } catch (IOException ignored) { }
                            });
                            upstream.getInputStream().transferTo(connection.getOutputStream());
                            upload.get(5, TimeUnit.SECONDS);
                            return true;
                        }
                    }
                });
                OkHttpClient.Builder builder = new OkHttpClient.Builder()
                    .sslSocketFactory(clientContext.getSocketFactory(), trustManager);
                Call call = ProxyConnectionProbe.newCall(
                    ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "user", "pass", 2),
                    HttpUrl.get("https://localhost:" + origin.getLocalPort() + "/check"), builder);
                try (Response response = call.execute()) { assertEquals(204, response.code()); }
                assertTrue(received.get(5, TimeUnit.SECONDS));
                assertTrue(forwarded.get(5, TimeUnit.SECONDS));
            }
        } finally {
            if (conscrypt != null) Security.insertProviderAt(conscrypt, conscryptPosition);
            worker.shutdownNow();
            Files.deleteIfExists(storePath);
            Files.deleteIfExists(outputPath);
            Files.deleteIfExists(directory);
        }
    }

    @Test public void classifiesWrappedNetworkFailuresWithoutUsingMessages() {
        assertEquals(ProxyConnectionProbe.Failure.DNS, ProxyConnectionProbe.classifyFailure(
            new IOException("network error", new java.net.UnknownHostException())));
        assertEquals(ProxyConnectionProbe.Failure.TLS, ProxyConnectionProbe.classifyFailure(
            new IOException("network error", new javax.net.ssl.SSLException("handshake"))));
        assertEquals(ProxyConnectionProbe.Failure.CONNECT, ProxyConnectionProbe.classifyFailure(
            new IOException("network error", new java.net.ConnectException())));
        assertEquals(ProxyConnectionProbe.Failure.TIMEOUT, ProxyConnectionProbe.classifyFailure(
            new IOException("network error", new SocketTimeoutException())));
        assertEquals(ProxyConnectionProbe.Failure.OTHER, ProxyConnectionProbe.classifyFailure(
            new IOException("Failed to authenticate with proxy")));
    }

    @Test public void rejectsUnsafeEndpoints() {
        ProxyConfiguration draft = ProxyConfiguration.direct(1);
        assertThrows(IllegalArgumentException.class, () -> ProxyConnectionProbe.newCall(draft,
            HttpUrl.get("http://example.invalid/")));
        assertThrows(IllegalArgumentException.class, () -> ProxyConnectionProbe.newCall(draft,
            HttpUrl.get("https://user:password@example.invalid/")));
        assertThrows(IllegalArgumentException.class, () -> ProxyConnectionProbe.newCall(draft,
            HttpUrl.get("https://example.invalid/#fragment")));
    }

    @Test public void draftUsesProxyAndCancellationStopsTheRequest() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            proxy.setSoTimeout(5000);
            ProxyConfiguration draft = ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 7);
            Call call = ProxyConnectionProbe.newCall(draft, HttpUrl.get("https://example.invalid/check"));
            Future<Boolean> completed = worker.submit(() -> {
                try (okhttp3.Response ignored = call.execute()) {
                    return true;
                } catch (IOException expected) {
                    return false;
                }
            });
            try (Socket connection = proxy.accept()) {
                connection.setSoTimeout(5000);
                BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII));
                assertTrue(input.readLine().startsWith("CONNECT example.invalid:443 "));
                String line;
                while ((line = input.readLine()) != null && !line.isEmpty()) {
                    assertFalse(line.regionMatches(true, 0, "Cookie:", 0, 7));
                    assertFalse(line.regionMatches(true, 0, "Authorization:", 0, 14));
                    assertFalse(line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20));
                }
                call.cancel();
                assertFalse(completed.get(5, TimeUnit.SECONDS));
                assertTrue(call.isCanceled());
            }
        } finally {
            worker.shutdownNow();
        }
    }

    @Test public void unavailableDraftFailsClosed() throws Exception {
        Call call = ProxyConnectionProbe.newCall(ProxyConfiguration.unavailable(1),
            HttpUrl.get("https://example.invalid/"));
        assertThrows(IOException.class, call::execute);
    }

    @Test public void authenticatedDraftUsesOnlyConfiguredProxy() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket proxy = new ServerSocket(0, 1, loopback);
             ServerSocket origin = new ServerSocket(0, 1, loopback)) {
            proxy.setSoTimeout(5000);
            origin.setSoTimeout(300);
            Future<Boolean> authenticated = worker.submit(() -> {
                try (Socket first = proxy.accept()) {
                    first.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(first.getInputStream(), StandardCharsets.US_ASCII));
                    if (!input.readLine().startsWith("CONNECT 127.0.0.1:" + origin.getLocalPort() + " ")) return false;
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20)
                            && !line.equalsIgnoreCase("Proxy-Authorization: Basic dXNlcjpwYXNz")) return false;
                        if (line.regionMatches(true, 0, "Cookie:", 0, 7)
                            || line.regionMatches(true, 0, "Authorization:", 0, 14)) return false;
                    }
                    first.getOutputStream().write(("HTTP/1.1 407 Proxy Authentication Required\r\n"
                        + "Proxy-Authenticate: Basic realm=\"test\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                }
                try (Socket second = proxy.accept()) {
                    second.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(second.getInputStream(), StandardCharsets.US_ASCII));
                    if (!input.readLine().startsWith("CONNECT 127.0.0.1:" + origin.getLocalPort() + " ")) return false;
                    boolean hasCredentials = false;
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.equalsIgnoreCase("Proxy-Authorization: Basic dXNlcjpwYXNz")) hasCredentials = true;
                        if (line.regionMatches(true, 0, "Cookie:", 0, 7)
                            || line.regionMatches(true, 0, "Authorization:", 0, 14)) return false;
                    }
                    second.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                    return hasCredentials;
                }
            });
            ProxyConfiguration draft = ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "user", "pass", 7);
            Call call = ProxyConnectionProbe.newCall(draft,
                HttpUrl.get("https://127.0.0.1:" + origin.getLocalPort() + "/check"));
            assertThrows(IOException.class, call::execute);
            assertTrue(authenticated.get(5, TimeUnit.SECONDS));
            assertThrows(SocketTimeoutException.class, origin::accept);
        } finally {
            worker.shutdownNow();
        }
    }
}
