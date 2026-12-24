// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.cache;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.security.NetworkSecurityPolicy;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.bumptech.glide.Glide;
import com.bumptech.glide.integration.okhttp3.OkHttpUrlLoader;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.request.FutureTarget;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.ProxyConfiguration;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SSLServerSocket;

import okhttp3.Credentials;
import okhttp3.OkHttpClient;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;

@RunWith(AndroidJUnit4.class)
public class GlideProxyDeviceTest {
    @Test public void httpsGlideLoadsThroughCurrentRoute() throws Exception {
        httpsGlideLoadsThroughCurrentRoute(false);
    }

    @Test public void httpsGlideAuthenticatesOnlyToProxy() throws Exception {
        httpsGlideLoadsThroughCurrentRoute(true);
    }

    private static void httpsGlideLoadsThroughCurrentRoute(boolean authenticated) throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        HeldCertificate certificate = new HeldCertificate.Builder().addSubjectAlternativeName("localhost").build();
        HandshakeCertificates serverCertificates = new HandshakeCertificates.Builder().heldCertificate(certificate).build();
        HandshakeCertificates clientCertificates = new HandshakeCertificates.Builder()
            .addTrustedCertificate(certificate.certificate()).build();
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        ExecutorService server = Executors.newCachedThreadPool();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        Glide glide = Glide.get(context);
        glide.getRegistry().replace(GlideUrl.class, InputStream.class,
            new OkHttpUrlLoader.Factory(new ProxyImageCallFactory(() -> Global.getProxyConfiguration(context),
                () -> new OkHttpClient.Builder().sslSocketFactory(clientCertificates.sslSocketFactory(),
                    clientCertificates.trustManager()))));
        try (SSLServerSocket origin = (SSLServerSocket) serverCertificates.sslContext()
                 .getServerSocketFactory().createServerSocket();
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.bind(new InetSocketAddress(loopback, 0));
            origin.setSoTimeout(10000);
            proxy.setSoTimeout(10000);
            String url = "https://localhost:" + origin.getLocalPort() + "/image.png";
            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            Future<String> direct = server.submit(() -> respond(origin));
            load(context, url);
            assertTrue(direct.get(10, TimeUnit.SECONDS).startsWith("GET /image.png "));

            Global.saveProxyConfiguration(context, ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(),
                authenticated ? "proxy-user" : null, authenticated ? "proxy-password" : null, 0L));
            AtomicBoolean originSawProxyAuthorization = new AtomicBoolean();
            Future<String> originRequest = server.submit(() -> respond(origin, originSawProxyAuthorization));
            Future<String> proxyRequest = server.submit(() -> {
                if (authenticated) {
                    try (Socket challenged = proxy.accept()) {
                        challenged.setSoTimeout(10000);
                        BufferedReader input = new BufferedReader(new InputStreamReader(challenged.getInputStream(), StandardCharsets.US_ASCII));
                        String line;
                        while ((line = input.readLine()) != null && !line.isEmpty()) { }
                        challenged.getOutputStream().write(("HTTP/1.1 407 Proxy Authentication Required\r\n"
                            + "Proxy-Authenticate: Basic realm=\"test\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
                    }
                }
                try (Socket downstream = proxy.accept()) {
                    downstream.setSoTimeout(10000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(downstream.getInputStream(), StandardCharsets.US_ASCII));
                    String request = input.readLine();
                    String line;
                    boolean authorized = false;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.regionMatches(true, 0, "Proxy-Authorization: ", 0, 21)) {
                            authorized = line.substring(21).equals(Credentials.basic("proxy-user", "proxy-password"));
                        }
                    }
                    if (authenticated) assertTrue(authorized);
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
            load(context, url);
            assertTrue(proxyRequest.get(10, TimeUnit.SECONDS).startsWith("CONNECT localhost:" + origin.getLocalPort() + " "));
            assertTrue(originRequest.get(10, TimeUnit.SECONDS).startsWith("GET /image.png "));
            assertFalse(originSawProxyAuthorization.get());
        } finally {
            glide.getRegistry().replace(GlideUrl.class, InputStream.class,
                new OkHttpUrlLoader.Factory(new ProxyImageCallFactory(() -> Global.getProxyConfiguration(context))));
            server.shutdownNow();
            Global.saveProxyConfiguration(context, previous);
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

    @Test public void glideLoadsThroughTheCurrentRoute() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        assumeTrue(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("127.0.0.1"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        ExecutorService server = Executors.newSingleThreadExecutor();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket origin = new ServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.setSoTimeout(10000);
            proxy.setSoTimeout(10000);
            String url = "http://127.0.0.1:" + origin.getLocalPort() + "/image.png";
            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            Future<String> directRequest = server.submit(() -> respond(origin));
            load(context, url);
            assertTrue(directRequest.get(10, TimeUnit.SECONDS).startsWith("GET /image.png "));

            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            Future<String> proxyRequest = server.submit(() -> respond(proxy));
            load(context, url);
            assertTrue(proxyRequest.get(10, TimeUnit.SECONDS).startsWith("GET " + url + " "));
        } finally {
            server.shutdownNow();
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void cachedImageRemainsAvailableAfterRouteSwitch() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        assumeTrue(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("127.0.0.1"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        ExecutorService server = Executors.newSingleThreadExecutor();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket origin = new ServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.setSoTimeout(10000);
            String url = "http://127.0.0.1:" + origin.getLocalPort() + "/image-"
                + java.util.UUID.randomUUID() + ".png";
            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            Future<String> directRequest = server.submit(() -> respond(origin));
            assertEquals(DataSource.REMOTE, loadWithDiskCache(context, url));
            assertTrue(directRequest.get(10, TimeUnit.SECONDS).startsWith("GET /image-"));

            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            assertEquals(DataSource.DATA_DISK_CACHE, loadWithDiskCache(context, url));
        } finally {
            server.shutdownNow();
            Global.saveProxyConfiguration(context, previous);
        }
    }

    private static DataSource loadWithDiskCache(Context context, String url) throws Exception {
        AtomicReference<DataSource> source = new AtomicReference<>();
        FutureTarget<Bitmap> target = Glide.with(context).asBitmap().load(url)
            .skipMemoryCache(true).diskCacheStrategy(DiskCacheStrategy.DATA)
            .listener(new RequestListener<Bitmap>() {
                @Override public boolean onLoadFailed(@Nullable GlideException exception, Object model,
                                                       @NonNull Target<Bitmap> target, boolean first) {
                    return false;
                }

                @Override public boolean onResourceReady(@NonNull Bitmap resource, @NonNull Object model,
                                                          Target<Bitmap> target, @NonNull DataSource dataSource,
                                                          boolean first) {
                    source.set(dataSource);
                    return false;
                }
            }).submit();
        try {
            Bitmap bitmap = target.get(10, TimeUnit.SECONDS);
            assertEquals(1, bitmap.getWidth());
            return source.get();
        } finally {
            Glide.with(context).clear(target);
        }
    }

    private static void load(Context context, String url) throws Exception {
        FutureTarget<Bitmap> target = Glide.with(context).asBitmap().load(url)
            .skipMemoryCache(true).diskCacheStrategy(DiskCacheStrategy.NONE).submit();
        try {
            Bitmap bitmap = target.get(10, TimeUnit.SECONDS);
            assertEquals(1, bitmap.getWidth());
            assertEquals(1, bitmap.getHeight());
        } finally {
            Glide.with(context).clear(target);
        }
    }

    private static String respond(ServerSocket server) throws Exception {
        return respond(server, new AtomicBoolean());
    }

    private static String respond(ServerSocket server, AtomicBoolean sawProxyAuthorization) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, encoded));
        bitmap.recycle();
        byte[] image = encoded.toByteArray();
        try (Socket socket = server.accept()) {
            socket.setSoTimeout(5000);
            BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            String request = input.readLine();
            String line;
            while ((line = input.readLine()) != null && !line.isEmpty()) {
                if (line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20)) {
                    sawProxyAuthorization.set(true);
                }
            }
            socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: "
                + image.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().write(image);
            return request;
        }
    }
}
