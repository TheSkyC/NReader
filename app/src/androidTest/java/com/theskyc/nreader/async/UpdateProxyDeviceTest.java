// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.security.NetworkSecurityPolicy;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.work.Data;
import androidx.work.ListenableWorker;
import androidx.work.WorkerFactory;
import androidx.work.WorkerParameters;
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor;

import com.google.common.util.concurrent.ListenableFuture;
import com.theskyc.nreader.BuildConfig;
import com.theskyc.nreader.async.update.UpdateDownloadRecord;
import com.theskyc.nreader.async.update.UpdatePhase;
import com.theskyc.nreader.async.update.UpdateState;
import com.theskyc.nreader.async.update.UpdateStateStore;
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
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import kotlin.coroutines.EmptyCoroutineContext;

@RunWith(AndroidJUnit4.class)
public class UpdateProxyDeviceTest {
    @Test public void httpsDownloadReachesProxyAndDoesNotFallBackWhenRejected() throws Exception {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(target.getPackageName().endsWith(".tagbenchmark"));
        String prefix = "proxy-update-https-test-" + UUID.randomUUID() + "-";
        Context context = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences(prefix + name, mode);
            }
        };
        ProxyConfiguration previous = Global.getProxyConfiguration(target);
        File previousFolder = Global.UPDATEFOLDER;
        File folder = new File(target.getCacheDir(), prefix);
        assertTrue(folder.mkdir());
        Global.UPDATEFOLDER = folder;
        UpdateStateStore store = new UpdateStateStore(context);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket origin = new ServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            proxy.setSoTimeout(5000);
            origin.setSoTimeout(500);
            Global.saveProxyConfiguration(target,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            UpdateDownloadRecord record = downloadRecord(folder,
                "https://127.0.0.1:" + origin.getLocalPort() + "/update.apk");
            store.save(UpdateState.available(record.getVersion(), 1L));
            assertTrue(store.claimScheduledDownload(record, 1L));
            Future<String> routed = worker.submit(() -> {
                try (Socket socket = proxy.accept()) {
                    socket.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                    String request = input.readLine();
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) { }
                    socket.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                    return request;
                }
            });
            assertEquals(ListenableWorker.Result.failure(), downloadWorker(context, record.getId()).doWork());
            assertTrue(routed.get(5, TimeUnit.SECONDS).startsWith("CONNECT 127.0.0.1:" + origin.getLocalPort() + " "));
            assertEquals(UpdatePhase.ERROR, store.load().getPhase());
            assertThrows(SocketTimeoutException.class, origin::accept);
        } finally {
            worker.shutdownNow();
            store.clear();
            Global.UPDATEFOLDER = previousFolder;
            Global.saveProxyConfiguration(target, previous);
            assertTrue(folder.delete());
        }
    }

    @Test public void updateDownloadWorkerUsesProxyAndFailsClosed() throws Exception {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(target.getPackageName().endsWith(".tagbenchmark"));
        assumeTrue("The test package does not permit a local cleartext fixture",
            NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("127.0.0.1"));
        String prefix = "proxy-update-test-" + UUID.randomUUID() + "-";
        Context context = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences(prefix + name, mode);
            }
        };
        ProxyConfiguration previous = Global.getProxyConfiguration(target);
        File previousFolder = Global.UPDATEFOLDER;
        File folder = new File(target.getCacheDir(), prefix);
        assertTrue(folder.mkdir());
        Global.UPDATEFOLDER = folder;
        UpdateStateStore store = new UpdateStateStore(context);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket origin = new ServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            proxy.setSoTimeout(5000);
            origin.setSoTimeout(500);
            Global.saveProxyConfiguration(target,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            String url = "http://127.0.0.1:" + origin.getLocalPort() + "/update.apk";
            UpdateDownloadRecord first = downloadRecord(folder, url);
            store.save(UpdateState.available(first.getVersion(), 1L));
            assertTrue(store.claimScheduledDownload(first, 1L));
            Future<String> routed = worker.submit(() -> respondWithArtifact(proxy));
            assertEquals(ListenableWorker.Result.success(), downloadWorker(context, first.getId()).doWork());
            assertTrue(routed.get(5, TimeUnit.SECONDS).startsWith("GET " + url + " "));
            assertEquals(UpdatePhase.READY_TO_INSTALL, store.load().getPhase());
            File apk = new File(store.load().getFilePath());
            assertTrue(apk.isFile());
            assertEquals(first.getSha256(), UpdateFileVerifier.sha256(apk));
            assertTrue(apk.delete());
            assertThrows(SocketTimeoutException.class, origin::accept);

            proxy.close();
            store.clear();
            UpdateDownloadRecord second = downloadRecord(folder, url);
            store.save(UpdateState.available(second.getVersion(), 1L));
            assertTrue(store.claimScheduledDownload(second, 1L));
            assertEquals(ListenableWorker.Result.failure(), downloadWorker(context, second.getId()).doWork());
            assertEquals(UpdatePhase.ERROR, store.load().getPhase());
            assertThrows(SocketTimeoutException.class, origin::accept);
        } finally {
            worker.shutdownNow();
            store.clear();
            Global.UPDATEFOLDER = previousFolder;
            Global.saveProxyConfiguration(target, previous);
            assertTrue(folder.delete());
        }
    }

    private static UpdateDownloadRecord downloadRecord(File folder, String url) {
        UUID id = UUID.randomUUID();
        File partial = new File(folder, "NReader-99.0.0-" + BuildConfig.FLAVOR + "-" + id + ".apk.part");
        return new UpdateDownloadRecord(id, "99.0.0", partial.getAbsolutePath(), url,
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", 3L);
    }

    private static UpdateDownloadWorker downloadWorker(Context context, UUID id) {
        Executor executor = Runnable::run;
        WorkerFactory factory = new WorkerFactory() {
            @Override public ListenableWorker createWorker(Context context, String name, WorkerParameters parameters) {
                return null;
            }
        };
        WorkerParameters parameters = new WorkerParameters(id, Data.EMPTY, Collections.emptyList(),
            new WorkerParameters.RuntimeExtras(), 0, 0, executor, EmptyCoroutineContext.INSTANCE,
            new WorkManagerTaskExecutor(executor), factory,
            (ignored, uuid, data) -> immediateFuture(),
            (ignored, uuid, info) -> immediateFuture());
        return new UpdateDownloadWorker(context, parameters, () -> true);
    }

    private static ListenableFuture<Void> immediateFuture() {
        return new ListenableFuture<Void>() {
            @Override public void addListener(Runnable listener, Executor executor) { executor.execute(listener); }
            @Override public boolean cancel(boolean mayInterruptIfRunning) { return false; }
            @Override public boolean isCancelled() { return false; }
            @Override public boolean isDone() { return true; }
            @Override public Void get() { return null; }
            @Override public Void get(long timeout, TimeUnit unit) { return null; }
        };
    }

    private static String respondWithArtifact(ServerSocket listener) throws Exception {
        try (Socket socket = listener.accept()) {
            socket.setSoTimeout(5000);
            BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            String request = input.readLine();
            String line;
            while ((line = input.readLine()) != null && !line.isEmpty()) { }
            socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 3\r\nConnection: close\r\n\r\nabc"
                .getBytes(StandardCharsets.US_ASCII));
            return request;
        }
    }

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
