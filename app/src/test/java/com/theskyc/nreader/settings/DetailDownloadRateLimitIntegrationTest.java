// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.os.SystemClock;

import com.theskyc.nreader.WorkManagerTestScope;
import com.theskyc.nreader.api.ApiRateLimiter;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.async.downloader.DownloadFailure;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class DetailDownloadRateLimitIntegrationTest {
    @Rule public final WorkManagerTestScope workManagerScope = new WorkManagerTestScope();

    @Test
    public void detailLimitPersistsAndResumesWithoutChargingUnsentAttempt() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        android.provider.Settings.Global.putInt(context.getContentResolver(),
            android.provider.Settings.Global.BOOT_COUNT, 1);
        context.deleteDatabase("Entries.db");
        OkHttpClient previous = Global.client;
        AtomicInteger received = new AtomicInteger();
        AtomicReference<String> lastRequest = new AtomicReference<>();
        try (DatabaseHelper database = new DatabaseHelper(context);
             ServerSocket server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))) {
            database.getWritableDatabase();
            Global.initFromShared(context);
            Thread responder = new Thread(() -> {
                while (!server.isClosed()) {
                    try (Socket socket = server.accept()) {
                        socket.setSoTimeout(5000);
                        BufferedReader input = new BufferedReader(new InputStreamReader(
                            socket.getInputStream(), StandardCharsets.US_ASCII));
                        String request = input.readLine();
                        if (request == null) continue;
                        String line;
                        while ((line = input.readLine()) != null && !line.isEmpty()) { }
                        lastRequest.set(request);
                        int count = received.incrementAndGet();
                        String response = count == 1 ? "HTTP/1.1 200 OK\r\n"
                            : "HTTP/1.1 429 Too Many Requests\r\nRetry-After: 60\r\n";
                        socket.getOutputStream().write((response
                            + "Content-Length: 2\r\nConnection: close\r\n\r\n{}")
                            .getBytes(StandardCharsets.US_ASCII));
                        socket.getOutputStream().flush();
                    } catch (java.io.IOException exception) {
                        if (!server.isClosed()) throw new RuntimeException(exception);
                    }
                }
            });
            responder.start();
            try {
                ApiRateLimiter limiter = new ApiRateLimiter(new ApiRateLimiter.Clock() {
                    @Override public long elapsedMillis() { return SystemClock.elapsedRealtime(); }
                    @Override public long wallMillis() { return System.currentTimeMillis(); }
                });
                int port = server.getLocalPort();
                Global.client = new OkHttpClient.Builder()
                    .addInterceptor(chain -> chain.proceed(chain.request().newBuilder()
                        .url(chain.request().url().newBuilder().scheme("http").host("127.0.0.1")
                            .port(port).build()).build()))
                    .addNetworkInterceptor(new SearchRateLimitInterceptor(limiter, request -> true,
                        () -> new SearchRatePolicy(10, 20, 60, 1, 1, 60, 15, 30, 60, 20, 30, 60, 30, 60, 60, 10, 7, 10, 300, 6, "fixture")))
                    .build();
                try (Response response = Global.client.newCall(new Request.Builder()
                    .url("https://nhentai.net/api/v2/galleries/1").build()).execute()) {
                    assertEquals(200, response.code());
                }
                GalleryDownloaderV2 task = new GalleryDownloaderV2(context, "Test", null, 123);
                org.robolectric.util.ReflectionHelpers.callInstanceMethod(task, "enablePersistence");
                assertTrue(org.robolectric.util.ReflectionHelpers.callInstanceMethod(task, "persistNow"));
                task.runDownload();
                assertEquals(DownloadFailure.RATE_LIMIT, task.getFailure());
                assertTrue(task.isWaitingForRetry());
                assertEquals(0, task.snapshot().getAsInteger("metadata_attempts").intValue());
                assertEquals(1, received.get());

                GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
                    .filter(item -> item.downloader().getId() == 123)
                    .findFirst().orElseThrow(AssertionError::new).downloader();
                assertTrue(restored.isWaitingForRetry());
                assertEquals(0, restored.snapshot().getAsInteger("metadata_attempts").intValue());
                restored.runDownload();
                assertEquals(1, received.get());
                ShadowSystemClock.advanceBy(Duration.ofSeconds(61));
                assertFalse(restored.isWaitingForRetry());
                restored.runDownload();
                assertEquals(2, received.get());
                assertTrue(lastRequest.get().startsWith("GET /api/v2/galleries/123?"));
                assertEquals(1, restored.snapshot().getAsInteger("metadata_attempts").intValue());
                assertEquals(DownloadFailure.RATE_LIMIT, restored.getFailure());
                assertTrue(restored.isWaitingForRetry());
            } finally {
                server.close();
                responder.join(5000);
                assertFalse(responder.isAlive());
            }
        } finally {
            DownloadTaskStore.restore(null, () -> { });
            Global.client = previous;
        }
    }
}
