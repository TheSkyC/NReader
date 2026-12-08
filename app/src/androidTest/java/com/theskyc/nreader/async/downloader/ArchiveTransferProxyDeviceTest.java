// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import static org.junit.Assert.assertFalse;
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
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.Credentials;
import okhttp3.HttpUrl;

@RunWith(AndroidJUnit4.class)
public class ArchiveTransferProxyDeviceTest {
    @Test public void archiveTransferUsesProxyAndDoesNotRetryOrExposeAccountHeaders() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        File staging = Files.createTempDirectory(context.getCacheDir().getCanonicalFile().toPath(), "proxy-archive-test-").toFile();
        ExecutorService server = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            proxy.setSoTimeout(5000);
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "proxy-user", "proxy-pass", 0L));
            AtomicBoolean proxyCredential = new AtomicBoolean();
            AtomicBoolean accountHeader = new AtomicBoolean();
            Future<String> request = server.submit(() -> {
                try (Socket socket = proxy.accept()) {
                    socket.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                    String firstLine = input.readLine();
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) {
                        if (line.equals("Proxy-Authorization: " + Credentials.basic("proxy-user", "proxy-pass")))
                            proxyCredential.set(true);
                        if (line.regionMatches(true, 0, "Authorization:", 0, 14)
                            || line.regionMatches(true, 0, "Cookie:", 0, 7)) accountHeader.set(true);
                    }
                    socket.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                    return firstLine;
                }
            });
            HttpUrl url = HttpUrl.get("https://archive-fixture.invalid/archive.zip");
            ArchiveTransferClient.Policy policy = new ArchiveTransferClient.Policy(
                Collections.singleton(url.host()), 1024, 5000);
            assertThrows(IOException.class, () -> ArchiveTransferClient.download(url, staging, policy, () -> true));
            assertTrue(request.get(5, TimeUnit.SECONDS).startsWith("CONNECT archive-fixture.invalid:443 "));
            assertTrue(proxyCredential.get());
            assertFalse(accountHeader.get());
            proxy.setSoTimeout(500);
            assertThrows(SocketTimeoutException.class, proxy::accept);
            assertFalse(new File(staging, "archive.zip.part").exists());
            assertFalse(new File(staging, "archive.zip").exists());
        } finally {
            server.shutdownNow();
            Global.saveProxyConfiguration(context, previous);
            assertTrue(staging.delete());
        }
    }
}
