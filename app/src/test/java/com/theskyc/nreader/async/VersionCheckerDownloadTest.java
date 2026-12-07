// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;
import androidx.work.Configuration;
import androidx.work.ListenableWorker;
import androidx.work.WorkManager;
import androidx.work.WorkerFactory;
import androidx.work.WorkerParameters;
import androidx.work.testing.TestDriver;
import androidx.work.testing.WorkManagerTestInitHelper;

import com.theskyc.nreader.R;
import com.theskyc.nreader.UpdateCenterActivity;
import com.theskyc.nreader.WorkManagerTestScope;
import com.theskyc.nreader.async.update.UpdateDownloadRecord;
import com.theskyc.nreader.async.update.UpdatePhase;
import com.theskyc.nreader.async.update.UpdateState;
import com.theskyc.nreader.async.update.UpdateStateStore;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowSystemClock;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.OkHttpClient;

@RunWith(RobolectricTestRunner.class)
public class VersionCheckerDownloadTest {
    @Rule public final WorkManagerTestScope workManagerScope = new WorkManagerTestScope();
    private static final String TEST_DIGEST = "0000000000000000000000000000000000000000000000000000000000000000";
    private ActivityController<AppCompatActivity> controller;
    private VersionChecker checker;
    private UpdateStateStore store;
    private File previousUpdateFolder;
    private ExecutorService workExecutor;

    @Before
    public void setUp() throws Exception {
        workExecutor = Executors.newFixedThreadPool(3);
        WorkerFactory factory = new WorkerFactory() {
            @Override public ListenableWorker createWorker(android.content.Context context, String name, WorkerParameters parameters) {
                return name.equals(UpdateDownloadWorker.class.getName())
                    ? new UpdateDownloadWorker(context, parameters, () -> true) : null;
            }
        };
        WorkManagerTestInitHelper.initializeTestWorkManager(RuntimeEnvironment.getApplication(),
            new Configuration.Builder().setExecutor(workExecutor).setWorkerFactory(factory).build(),
            WorkManagerTestInitHelper.ExecutorsMode.PRESERVE_EXECUTORS);
        controller = Robolectric.buildActivity(AppCompatActivity.class).setup();
        AppCompatActivity activity = controller.get();
        store = new UpdateStateStore(activity);
        store.clear();
        store.save(UpdateState.available("99.0.0", 1L));
        new UpdateMetadataStore(activity).saveSelectedRelease("99.0.0", Integer.MAX_VALUE,
            "http://127.0.0.1/update.apk", "", false, TEST_DIGEST, -1L);
        previousUpdateFolder = Global.UPDATEFOLDER;
        Global.UPDATEFOLDER = new File(activity.getCacheDir(), "update-download-test");
        assertTrue(Global.UPDATEFOLDER.isDirectory() || Global.UPDATEFOLDER.mkdirs());
        checker = new VersionChecker(activity, false, null, false);
        VersionChecker.GitHubRelease release = new VersionChecker.GitHubRelease();
        release.versionCode = "99.0.0";
        setField("latestRelease", release);
    }

    @After
    public void tearDown() {
        checker.cancel();
        UpdateDownloadManager.cancel(controller.get());
        store.clear();
        Global.UPDATEFOLDER = previousUpdateFolder;
        controller.pause().stop().destroy();
        workExecutor.shutdownNow();
    }

    @Test
    public void connectionFailurePersistsAnError() throws Exception {
        int unusedPort;
        try (ServerSocket server = new ServerSocket(0)) {
            unusedPort = server.getLocalPort();
        }
        setField("downloadUrl", "http://127.0.0.1:" + unusedPort + "/update.apk");

        checker.startDownload();
        startScheduledWork();
        awaitPhase(UpdatePhase.ERROR);

        assertEquals("download", store.load().getErrorCode());
    }

    @Test
    public void missingDigestIsRejectedBeforeDownloadStarts() {
        UpdateDownloadManager.start(controller.get(), "99.0.0", "http://127.0.0.1/update.apk",
            null, -1L, Global.UPDATEFOLDER);
        assertEquals(UpdatePhase.ERROR, store.load().getPhase());
        assertFalse(UpdateDownloadManager.isActive(store.load().getFilePath()));
    }

    @Test
    public void retryFromThePromptUsesPersistedReleaseAndClaimsOneTask() {
        store.save(UpdateState.error("99.0.0", null, "download", 2L));
        checker.startSelectedDownload("99.0.1");
        assertEquals(UpdatePhase.ERROR, store.load().getPhase());

        checker.startSelectedDownload("99.0.0");
        UpdateDownloadRecord record = store.loadDownloadRecord();
        assertNotNull(record);
        assertEquals("http://127.0.0.1/update.apk", record.getUrl());
        assertEquals(TEST_DIGEST, record.getSha256());

        checker.startSelectedDownload("99.0.0");
        assertEquals(record.getId(), store.loadDownloadRecord().getId());
    }

    @Test
    public void loopbackHttpDownloadDoesNotFollowRedirects() throws Exception {
        try (ServerSocket origin = new ServerSocket(0); ServerSocket destination = new ServerSocket(0)) {
            destination.setSoTimeout(1000);
            Thread serverThread = new Thread(() -> {
                try (Socket socket = origin.accept()) {
                    String response = "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:"
                        + destination.getLocalPort() + "/other.apk\r\nContent-Length: 0\r\n\r\n";
                    socket.getOutputStream().write(response.getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                } catch (Exception ignored) {
                }
            });
            serverThread.start();
            try {
                UpdateDownloadManager.start(controller.get(), "99.0.0",
                    "http://127.0.0.1:" + origin.getLocalPort() + "/update.apk", TEST_DIGEST, -1L, Global.UPDATEFOLDER);
                startScheduledWork();
                awaitPhase(UpdatePhase.ERROR);
                try (Socket ignored = destination.accept()) {
                    throw new AssertionError("Redirect destination must not be contacted");
                } catch (SocketTimeoutException expected) {
                    // The original request must not connect to the redirect destination.
                }
                Field clientField = UpdateDownloadWorker.class.getDeclaredField("CLIENT");
                clientField.setAccessible(true);
                assertFalse(((OkHttpClient) clientField.get(null)).followSslRedirects());
            } finally {
                serverThread.join(5000L);
            }
        }
    }

    @Test
    public void downloadSurvivesPageStopReportsProgressAndFinishes() throws Exception {
        byte[] payload = "nreader-controlled-download".getBytes(StandardCharsets.UTF_8);
        File expected = File.createTempFile("nreader-expected", ".apk", controller.get().getCacheDir());
        try (FileOutputStream output = new FileOutputStream(expected)) {
            output.write(payload);
        }
        String digest = UpdateFileVerifier.sha256(expected);
        //noinspection ResultOfMethodCallIgnored
        expected.delete();
        try (ServerSocket server = new ServerSocket(0)) {
            CountDownLatch firstChunk = new CountDownLatch(1);
            CountDownLatch nextChunk = new CountDownLatch(1);
            CountDownLatch finish = new CountDownLatch(1);
            Thread serverThread = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: "
                        + payload.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().write(payload, 0, 1);
                    socket.getOutputStream().flush();
                    firstChunk.countDown();
                    if (!nextChunk.await(5, TimeUnit.SECONDS)) return;
                    socket.getOutputStream().write(payload, 1, 1);
                    socket.getOutputStream().flush();
                    if (!finish.await(5, TimeUnit.SECONDS)) return;
                    socket.getOutputStream().write(payload, 2, payload.length - 2);
                    socket.getOutputStream().flush();
                } catch (Exception ignored) {
                }
            });
            serverThread.start();
            boolean paused = false;
            try {
                controller.get().getSharedPreferences("UpdateNotification", 0).edit()
                    .putString("notified_ready", "99.0.0").commit();
                UpdateDownloadManager.start(controller.get(), "99.0.0",
                    "http://127.0.0.1:" + server.getLocalPort() + "/update.apk", digest,
                    payload.length, Global.UPDATEFOLDER);
                startScheduledWork();
                assertTrue(firstChunk.await(5, TimeUnit.SECONDS));
                String partialPath = store.load().getFilePath();
                UpdateDownloadRecord record = store.loadDownloadRecord();
                assertNotNull(record);
                assertEquals(partialPath, record.getFilePath());
                assertTrue(partialPath.contains(record.getId().toString()));
                assertEquals(digest, record.getSha256());
                assertEquals(payload.length, record.getSize());
                long firstDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (new File(partialPath).length() == 0L && System.nanoTime() < firstDeadline) Thread.sleep(10L);
                assertTrue(new File(partialPath).length() > 0L);
                assertFalse(controller.get().getSharedPreferences("UpdateNotification", 0).contains("notified_ready"));
                controller.pause().stop();
                paused = true;
                checker.cancel();
                assertEquals(partialPath, UpdateStateRecovery.reconcileStored(controller.get()).getFilePath());
                ShadowSystemClock.advanceBy(Duration.ofMillis(600));
                nextChunk.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (store.load().getDownloadedBytes() == 0L && System.nanoTime() < deadline) Thread.sleep(10L);
                assertTrue(store.load().getDownloadedBytes() > 0L);
                finish.countDown();
                awaitPhase(UpdatePhase.READY_TO_INSTALL);
                assertNull(store.loadDownloadRecord());
                File downloaded = new File(store.load().getFilePath());
                assertEquals(digest, UpdateFileVerifier.sha256(downloaded));
                //noinspection ResultOfMethodCallIgnored
                downloaded.delete();
            } finally {
                nextChunk.countDown();
                finish.countDown();
                serverThread.join(5000L);
                if (paused) controller.restart().start().resume();
            }
        }
    }

    @Test
    public void recreatedUpdateCenterCanCancelTheExistingDownload() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            CountDownLatch accepted = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            Thread serverThread = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1000000\r\n\r\nx".getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                    accepted.countDown();
                    release.await(5, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                }
            });
            serverThread.start();
            ActivityController<UpdateCenterActivity> center = null;
            try {
                UpdateDownloadManager.start(controller.get(), "99.0.0",
                    "http://127.0.0.1:" + server.getLocalPort() + "/update.apk", TEST_DIGEST, -1L, Global.UPDATEFOLDER);
                startScheduledWork();
                assertTrue(accepted.await(5, TimeUnit.SECONDS));
                String path = store.load().getFilePath();
                center = Robolectric.buildActivity(UpdateCenterActivity.class).setup();
                center.recreate();
                assertEquals(UpdatePhase.DOWNLOADING, store.load().getPhase());
                assertEquals(path, store.load().getFilePath());
                assertTrue(UpdateDownloadManager.isActive(path));
                center.get().findViewById(R.id.update_secondary).performClick();
                assertEquals(UpdatePhase.AVAILABLE, store.load().getPhase());
                assertNull(store.loadDownloadRecord());
                long stopDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (UpdateDownloadManager.isActive(path) && System.nanoTime() < stopDeadline) Thread.sleep(10L);
                assertFalse(UpdateDownloadManager.isActive(path));
            } finally {
                if (center != null) center.pause().stop().destroy();
                UpdateDownloadManager.cancel(controller.get());
                release.countDown();
                serverThread.join(5000L);
            }
        }
    }

    @Test
    public void cancelAndRetryKeepTheNewAttemptWhenOldCallFinishes() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            CountDownLatch firstAccepted = new CountDownLatch(1);
            CountDownLatch secondAccepted = new CountDownLatch(1);
            CountDownLatch releaseServer = new CountDownLatch(1);
            Thread serverThread = new Thread(() -> {
                try (Socket first = server.accept()) {
                    first.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1000000\r\n\r\nx".getBytes(StandardCharsets.US_ASCII));
                    first.getOutputStream().flush();
                    firstAccepted.countDown();
                    try (Socket second = server.accept()) {
                        secondAccepted.countDown();
                        releaseServer.await(10, TimeUnit.SECONDS);
                    }
                } catch (Exception ignored) {
                }
            });
            serverThread.start();
            try {
                setField("downloadUrl", "http://127.0.0.1:" + server.getLocalPort() + "/update.apk");
                checker.startDownload();
                startScheduledWork();
                assertTrue(firstAccepted.await(5, TimeUnit.SECONDS));
                String firstPath = store.load().getFilePath();
                long fileDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while ((!new File(firstPath).isFile() || new File(firstPath).length() == 0L)
                    && System.nanoTime() < fileDeadline) Thread.sleep(10L);
                assertTrue(new File(firstPath).length() > 0L);
                checker.cancel();
                assertTrue(UpdateDownloadManager.isActive(firstPath));
                assertEquals(firstPath, UpdateStateRecovery.reconcileStored(controller.get()).getFilePath());
                assertTrue(new File(firstPath).isFile());
                VersionChecker other = new VersionChecker(controller.get(), false, null, false);
                VersionChecker.GitHubRelease sameRelease = new VersionChecker.GitHubRelease();
                sameRelease.versionCode = "99.0.0";
                setField(other, "latestRelease", sameRelease);
                setField(other, "downloadUrl", "http://127.0.0.1:" + server.getLocalPort() + "/update.apk");
                new UpdateMetadataStore(controller.get()).saveSelectedRelease("99.0.0", Integer.MAX_VALUE,
                    "http://127.0.0.1:" + server.getLocalPort() + "/update.apk", "", false, TEST_DIGEST, -1L);
                other.startDownload();
                assertEquals(firstPath, store.load().getFilePath());
                assertEquals(0, ((OkHttpClient) getField(other, "updateClient")).dispatcher().runningCallsCount());
                File folder = Global.UPDATEFOLDER;
                File invalidFolder = File.createTempFile("nreader-update", ".tmp", controller.get().getCacheDir());
                Global.UPDATEFOLDER = invalidFolder;
                try {
                    other.startDownload();
                    assertEquals(firstPath, store.load().getFilePath());
                } finally {
                    Global.UPDATEFOLDER = folder;
                    //noinspection ResultOfMethodCallIgnored
                    invalidFolder.delete();
                }
                other.cancelDownload();
                assertEquals(UpdatePhase.AVAILABLE, store.load().getPhase());

                other.startDownload();
                startScheduledWork();
                assertTrue(secondAccepted.await(5, TimeUnit.SECONDS));
                String secondPath = store.load().getFilePath();
                assertNotEquals(firstPath, secondPath);
                Field clientField = UpdateDownloadWorker.class.getDeclaredField("CLIENT");
                clientField.setAccessible(true);
                OkHttpClient client = (OkHttpClient) clientField.get(null);
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (client.dispatcher().runningCallsCount() != 1 && System.nanoTime() < deadline) {
                    Thread.sleep(10L);
                }
                assertEquals(1, client.dispatcher().runningCallsCount());
                assertEquals(UpdatePhase.DOWNLOADING, store.load().getPhase());
                assertEquals(secondPath, store.load().getFilePath());
                assertTrue(!new File(firstPath).exists());
            } finally {
                UpdateDownloadManager.cancel(controller.get());
                releaseServer.countDown();
                serverThread.join(5000L);
            }
        }
    }

    @Test
    public void installValidationIsDeduplicatedAndCannotPublishAfterStateChanges() throws Exception {
        File apk = File.createTempFile("nreader-install", ".apk", controller.get().getCacheDir());
        try (FileOutputStream output = new FileOutputStream(apk)) {
            output.write(new byte[] {1, 2, 3});
        }
        new UpdateMetadataStore(controller.get()).saveSelectedRelease(
            "99.0.0", 99L, "https://example.invalid/update.apk", "", false,
            UpdateFileVerifier.sha256(apk), apk.length());
        store.save(UpdateState.readyToInstall("99.0.0", apk.getAbsolutePath(), apk.length(), 1L));
        ExecutorService executor = (ExecutorService) getField("INSTALL_VALIDATOR");
        AtomicBoolean active = (AtomicBoolean) getField("INSTALL_VALIDATION_ACTIVE");
        CountDownLatch blockerStarted = new CountDownLatch(1);
        CountDownLatch unblock = new CountDownLatch(1);
        executor.execute(() -> {
            blockerStarted.countDown();
            try {
                unblock.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            assertTrue(blockerStarted.await(5, TimeUnit.SECONDS));
            assertTrue(checker.installReadyUpdate());
            assertFalse(checker.installReadyUpdate());
            store.save(UpdateState.idle(2L));
            unblock.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (active.get() && System.nanoTime() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Thread.sleep(10L);
            }
            assertFalse(active.get());
            assertEquals(UpdatePhase.IDLE, store.load().getPhase());
        } finally {
            unblock.countDown();
            //noinspection ResultOfMethodCallIgnored
            apk.delete();
        }
    }

    @Test
    public void installValidationDoesNotPublishAfterActivityPauses() throws Exception {
        File apk = File.createTempFile("nreader-install", ".apk", controller.get().getCacheDir());
        try (FileOutputStream output = new FileOutputStream(apk)) {
            output.write(new byte[] {1, 2, 3});
        }
        new UpdateMetadataStore(controller.get()).saveSelectedRelease(
            "99.0.0", 99L, "https://example.invalid/update.apk", "", false,
            UpdateFileVerifier.sha256(apk), apk.length());
        store.save(UpdateState.readyToInstall("99.0.0", apk.getAbsolutePath(), apk.length(), 1L));
        ExecutorService executor = (ExecutorService) getField("INSTALL_VALIDATOR");
        AtomicBoolean active = (AtomicBoolean) getField("INSTALL_VALIDATION_ACTIVE");
        CountDownLatch blockerStarted = new CountDownLatch(1);
        CountDownLatch unblock = new CountDownLatch(1);
        executor.execute(() -> {
            blockerStarted.countDown();
            try {
                unblock.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            assertTrue(blockerStarted.await(5, TimeUnit.SECONDS));
            assertTrue(checker.installReadyUpdate());
            controller.pause();
            unblock.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (active.get() && System.nanoTime() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Thread.sleep(10L);
            }
            assertFalse(active.get());
            assertEquals(UpdatePhase.READY_TO_INSTALL, store.load().getPhase());
        } finally {
            unblock.countDown();
            controller.resume();
            //noinspection ResultOfMethodCallIgnored
            apk.delete();
        }
    }

    private void awaitPhase(UpdatePhase phase) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (store.load().getPhase() != phase && System.nanoTime() < deadline) Thread.sleep(10L);
        assertEquals(phase, store.load().getPhase());
    }

    private void startScheduledWork() throws Exception {
        UpdateDownloadRecord record = store.loadDownloadRecord();
        assertNotNull(record);
        WorkManager manager = WorkManager.getInstance(controller.get());
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (manager.getWorkInfoById(record.getId()).get(2L, TimeUnit.SECONDS) == null
            && System.nanoTime() < deadline) Thread.sleep(10L);
        assertNotNull(manager.getWorkInfoById(record.getId()).get(2L, TimeUnit.SECONDS));
        TestDriver driver = WorkManagerTestInitHelper.getTestDriver(controller.get());
        assertNotNull(driver);
        driver.setAllConstraintsMet(record.getId());
        long startDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (store.load().getPhase() == UpdatePhase.QUEUED && System.nanoTime() < startDeadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10L);
        }
    }

    private void setField(String name, Object value) throws Exception {
        setField(checker, name, value);
    }

    private void setField(VersionChecker target, String name, Object value) throws Exception {
        Field field = VersionChecker.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private Object getField(String name) throws Exception {
        return getField(checker, name);
    }

    private Object getField(VersionChecker target, String name) throws Exception {
        Field field = VersionChecker.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
}
