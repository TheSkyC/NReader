// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.security.NetworkSecurityPolicy;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.work.Configuration;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.ListenableWorker;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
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
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SSLServerSocket;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;
import kotlin.coroutines.EmptyCoroutineContext;

@RunWith(AndroidJUnit4.class)
public class UpdateProxyDeviceTest {
    private static final int ANDROID_SYSTEM_PROXY_TEST_PORT = 18765;

    @Test public void httpsDownloadSucceedsThroughForwardingProxy() throws Exception {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(target.getPackageName().endsWith(".tagbenchmark"));
        String prefix = "proxy-update-tls-test-" + UUID.randomUUID() + "-";
        Context context = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences(prefix + name, mode);
            }
        };
        HeldCertificate certificate = new HeldCertificate.Builder().addSubjectAlternativeName("localhost").build();
        HandshakeCertificates serverCertificates = new HandshakeCertificates.Builder().heldCertificate(certificate).build();
        HandshakeCertificates clientCertificates = new HandshakeCertificates.Builder()
            .addTrustedCertificate(certificate.certificate()).build();
        OkHttpClient client = new OkHttpClient.Builder()
            .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager())
            .callTimeout(15, TimeUnit.SECONDS).followSslRedirects(false).build();
        ProxyConfiguration previous = Global.getProxyConfiguration(target);
        java.lang.reflect.Field proxyInitialized = Global.class.getDeclaredField("proxyInitialized");
        proxyInitialized.setAccessible(true);
        java.lang.reflect.Field globalClient = Global.class.getDeclaredField("client");
        globalClient.setAccessible(true);
        boolean previousProxyInitialized = proxyInitialized.getBoolean(null);
        OkHttpClient previousClient = (OkHttpClient) globalClient.get(null);
        File previousFolder = Global.UPDATEFOLDER;
        File folder = new File(target.getCacheDir(), prefix);
        assertTrue(folder.mkdir());
        Global.UPDATEFOLDER = folder;
        UpdateStateStore store = new UpdateStateStore(context);
        ExecutorService server = Executors.newCachedThreadPool();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (SSLServerSocket origin = (SSLServerSocket) serverCertificates.sslContext()
                 .getServerSocketFactory().createServerSocket();
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.bind(new java.net.InetSocketAddress(loopback, 0));
            origin.setSoTimeout(10000);
            proxy.setSoTimeout(10000);
            Global.saveProxyConfiguration(target,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            // Simulate a new worker process loading the persisted route on first use.
            proxyInitialized.setBoolean(null, false);
            globalClient.set(null, null);
            UpdateDownloadRecord record = downloadRecord(folder,
                "https://localhost:" + origin.getLocalPort() + "/update.apk");
            store.save(UpdateState.available(record.getVersion(), 1L));
            assertTrue(store.claimScheduledDownload(record, 1L));
            Future<String> originRequest = server.submit(() -> respondWithArtifact(origin));
            Future<String> proxyRequest = server.submit(() -> {
                try (Socket downstream = proxy.accept()) {
                    downstream.setSoTimeout(10000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(downstream.getInputStream(), StandardCharsets.US_ASCII));
                    String request = input.readLine();
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) { }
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
            assertEquals(ListenableWorker.Result.success(), downloadWorker(context, record.getId(), client).doWork());
            assertTrue(proxyRequest.get(10, TimeUnit.SECONDS).startsWith("CONNECT localhost:" + origin.getLocalPort() + " "));
            assertTrue(originRequest.get(10, TimeUnit.SECONDS).startsWith("GET /update.apk "));
            assertEquals(UpdatePhase.READY_TO_INSTALL, store.load().getPhase());
            File apk = new File(store.load().getFilePath());
            assertEquals(record.getSha256(), UpdateFileVerifier.sha256(apk));
            assertTrue(apk.delete());
        } finally {
            server.shutdownNow();
            store.clear();
            Global.UPDATEFOLDER = previousFolder;
            Global.saveProxyConfiguration(target, previous);
            globalClient.set(null, previousClient);
            proxyInitialized.setBoolean(null, previousProxyInitialized);
            assertTrue(folder.delete());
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
        return downloadWorker(context, id, null);
    }

    private static UpdateDownloadWorker downloadWorker(Context context, UUID id, OkHttpClient client) {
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
        return client == null ? new UpdateDownloadWorker(context, parameters, () -> true)
            : new UpdateDownloadWorker(context, parameters, () -> true, client);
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

    @Test public void updateCheckWorkerFetchesFeedThroughConfiguredProxy() throws Exception {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(target.getPackageName().endsWith(".tagbenchmark"));
        assumeTrue("The test package does not permit a local cleartext fixture",
            NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("127.0.0.1"));
        String prefix = "proxy-update-check-" + UUID.randomUUID() + "-";
        Context context = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences(prefix + name, mode);
            }
        };
        ProxyConfiguration previous = Global.getProxyConfiguration(target);
        ExecutorService workerExecutor = Executors.newSingleThreadExecutor();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket origin = new ServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.setSoTimeout(500);
            proxy.setSoTimeout(5000);
            Global.saveProxyConfiguration(target,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            String feedUrl = "http://127.0.0.1:" + origin.getLocalPort() + "/feed";
            String assetUrl = "http://127.0.0.1:" + origin.getLocalPort() + "/NReader-99.0.0-"
                + BuildConfig.FLAVOR + "-fixture.apk";
            String digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
            String manifest = "{\"schemaVersion\":1,\"versionName\":\"99.0.0\",\"versionCode\":999999999,"
                + "\"channel\":\"stable\",\"assets\":[{\"id\":\"fixture\",\"flavor\":\""
                + BuildConfig.FLAVOR + "\",\"packageName\":\"" + context.getPackageName()
                + "\",\"url\":\"" + assetUrl + "\",\"sha256\":\"" + digest
                + "\",\"minSdk\":26,\"sizeBytes\":3}] }";
            String feedBody = "{\"schemaVersion\":1,\"stable\":" + manifest + ",\"beta\":null}";
            Future<String> proxyRequest = workerExecutor.submit(() -> {
                try (Socket socket = proxy.accept()) {
                    socket.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                    String request = input.readLine();
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) { }
                    byte[] body = feedBody.getBytes(StandardCharsets.UTF_8);
                    socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                        + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().write(body);
                    return request;
                }
            });
            assertEquals(ListenableWorker.Result.success(), updateCheckWorker(context, feedUrl).doWork());
            assertTrue(proxyRequest.get(5, TimeUnit.SECONDS).startsWith("GET " + feedUrl + " "));
            assertEquals("99.0.0", new UpdateMetadataStore(context).getSelectedVersion());
            assertEquals(UpdatePhase.AVAILABLE, new UpdateStateStore(context).load().getPhase());
            assertThrows(SocketTimeoutException.class, origin::accept);
        } finally {
            workerExecutor.shutdownNow();
            Global.saveProxyConfiguration(target, previous);
            for (String name : new String[]{"UpdateMetadata", "UpdateState"}) {
                context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
            }
        }
    }

    @Test public void updateCheckWorkerRoutesHttpsFailuresThroughProxyWithoutDirectFallback() throws Exception {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(target.getPackageName().endsWith(".tagbenchmark"));
        String prefix = "proxy-update-check-https-" + UUID.randomUUID() + "-";
        Context context = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences(prefix + name, mode);
            }
        };
        ProxyConfiguration previous = Global.getProxyConfiguration(target);
        ExecutorService workerExecutor = Executors.newSingleThreadExecutor();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket origin = new ServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 2, loopback)) {
            origin.setSoTimeout(500);
            proxy.setSoTimeout(5000);
            Global.saveProxyConfiguration(target,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            String feedUrl = "https://localhost:" + origin.getLocalPort() + "/feed";
            String fallbackUrl = "https://localhost:" + origin.getLocalPort() + "/releases";
            Future<String> proxyRequests = workerExecutor.submit(() -> {
                StringBuilder requests = new StringBuilder();
                for (int index = 0; index < 2; index++) {
                    try (Socket socket = proxy.accept()) {
                        socket.setSoTimeout(5000);
                        BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                        if (index > 0) requests.append('\n');
                        requests.append(input.readLine());
                        String line;
                        while ((line = input.readLine()) != null && !line.isEmpty()) { }
                        socket.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    }
                }
                return requests.toString();
            });
            assertEquals(ListenableWorker.Result.retry(), updateCheckWorker(context, feedUrl, fallbackUrl).doWork());
            String observed = proxyRequests.get(5, TimeUnit.SECONDS);
            assertTrue(observed.contains("CONNECT localhost:" + origin.getLocalPort() + " "));
            assertTrue(observed.contains("localhost:" + origin.getLocalPort()));
            assertThrows(SocketTimeoutException.class, origin::accept);
        } finally {
            workerExecutor.shutdownNow();
            Global.saveProxyConfiguration(target, previous);
            for (String name : new String[]{"UpdateMetadata", "UpdateState"}) {
                context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
            }
        }
    }

    @Test public void followSystemUsesAndroidGlobalProxyForHttpsRequests() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        ExecutorService proxyExecutor = Executors.newSingleThreadExecutor();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket proxy = new ServerSocket(ANDROID_SYSTEM_PROXY_TEST_PORT, 1, loopback)) {
            proxy.setSoTimeout(5000);
            Global.saveProxyConfiguration(context, ProxyConfiguration.followSystem(0L));
            Future<String> observed = proxyExecutor.submit(() -> {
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
            OkHttpClient client = Global.applyProxy(context,
                new OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS)).build();
            assertThrows(IOException.class, () -> client.newCall(new Request.Builder()
                .url("https://system-proxy-observation.invalid/route-check").build()).execute());
            assertTrue(observed.get(5, TimeUnit.SECONDS)
                .startsWith("CONNECT system-proxy-observation.invalid:443 "));
        } finally {
            proxyExecutor.shutdownNow();
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void workManagerCancellationStopsUpdateProxyRequestAndKeepsQueuedState() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        File previousFolder = Global.UPDATEFOLDER;
        File folder = new File(context.getCacheDir(), "proxy-update-workmanager-" + UUID.randomUUID());
        assertTrue(folder.mkdir());
        Global.UPDATEFOLDER = folder;
        ExecutorService proxyExecutor = Executors.newSingleThreadExecutor();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        UpdateStateStore store = new UpdateStateStore(context);
        UUID id = UUID.randomUUID();
        WorkManager manager = null;
        String uniqueWorkName = "proxy-update-cancel-" + id;
        try (ServerSocket origin = new ServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.setSoTimeout(500);
            proxy.setSoTimeout(5000);
            NotificationManager notifications = context.getSystemService(NotificationManager.class);
            assertTrue(notifications != null);
            notifications.createNotificationChannel(new NotificationChannel(Global.CHANNEL_ID4,
                context.getString(com.theskyc.nreader.R.string.channel4_name), NotificationManager.IMPORTANCE_DEFAULT));
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            try {
                manager = WorkManager.getInstance(context);
            } catch (IllegalStateException notInitialized) {
                WorkManager.initialize(context, new Configuration.Builder().build());
                manager = WorkManager.getInstance(context);
            }
            UpdateDownloadRecord record = downloadRecord(folder,
                "https://localhost:" + origin.getLocalPort() + "/update.apk");
            // Keep the WorkManager UUID and durable task identity identical.
            id = record.getId();
            store.save(UpdateState.available(record.getVersion(), 1L));
            assertTrue(store.claimScheduledDownload(record, 1L));
            OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(UpdateDownloadWorker.class)
                .setId(id).build();
            CountDownLatch proxyAccepted = new CountDownLatch(1);
            AtomicReference<String> observedRequest = new AtomicReference<>();
            Future<String> proxyRequest = proxyExecutor.submit(() -> {
                try (Socket socket = proxy.accept()) {
                    socket.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(
                        socket.getInputStream(), StandardCharsets.US_ASCII));
                    String requestLine = input.readLine();
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) { }
                    observedRequest.set(requestLine);
                    proxyAccepted.countDown();
                    while (input.read() != -1) { }
                    return requestLine;
                }
            });
            manager.enqueueUniqueWork(uniqueWorkName, ExistingWorkPolicy.KEEP, request)
                .getResult().get(10, TimeUnit.SECONDS);
            assertTrue("Update request never reached the configured proxy", proxyAccepted.await(15, TimeUnit.SECONDS));
            assertTrue(observedRequest.get().startsWith("CONNECT localhost:" + origin.getLocalPort() + " "));
            assertEquals(WorkInfo.State.RUNNING, manager.getWorkInfoById(id).get(10, TimeUnit.SECONDS).getState());
            manager.cancelWorkById(id).getResult().get(10, TimeUnit.SECONDS);
            assertTrue("Canceled proxy request did not close", proxyRequest.get(10, TimeUnit.SECONDS)
                .startsWith("CONNECT localhost:" + origin.getLocalPort() + " "));
            long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(15);
            WorkInfo info;
            do {
                info = manager.getWorkInfoById(id).get(5, TimeUnit.SECONDS);
                if (info.getState() == WorkInfo.State.CANCELLED) break;
                Thread.sleep(100);
            } while (System.currentTimeMillis() < deadline);
            assertEquals(WorkInfo.State.CANCELLED, info.getState());
            assertEquals(UpdatePhase.QUEUED, store.load().getPhase());
            assertThrows(SocketTimeoutException.class, origin::accept);
        } finally {
            proxyExecutor.shutdownNow();
            if (manager != null) manager.cancelUniqueWork(uniqueWorkName).getResult().get(10, TimeUnit.SECONDS);
            store.clear();
            Global.saveProxyConfiguration(context, previous);
            Global.UPDATEFOLDER = previousFolder;
            if (folder.exists()) Files.deleteIfExists(folder.toPath());
        }
    }

    private static UpdateCheckWorker updateCheckWorker(Context context, String feedUrl) {
        return updateCheckWorker(context, feedUrl, "http://127.0.0.1:1/releases");
    }

    private static UpdateCheckWorker updateCheckWorker(Context context, String feedUrl, String fallbackUrl) {
        Executor executor = Runnable::run;
        WorkerFactory factory = new WorkerFactory() {
            @Override public ListenableWorker createWorker(Context context, String name, WorkerParameters parameters) {
                return null;
            }
        };
        WorkerParameters parameters = new WorkerParameters(UUID.randomUUID(), Data.EMPTY, Collections.emptyList(),
            new WorkerParameters.RuntimeExtras(), 0, 0, executor, EmptyCoroutineContext.INSTANCE,
            new WorkManagerTaskExecutor(executor), factory,
            (ignored, uuid, data) -> immediateFuture(),
            (ignored, uuid, info) -> immediateFuture());
        return new UpdateCheckWorker(context, parameters, () -> true, () -> true, () -> true,
            () -> fallbackUrl, feedUrl);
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
