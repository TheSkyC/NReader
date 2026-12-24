// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;
import androidx.work.Configuration;
import androidx.work.testing.WorkManagerTestInitHelper;

import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.async.database.GalleryStateRepository;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.files.LocalDownloadState;
import com.theskyc.nreader.settings.DownloadPreferences;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.json.JSONObject;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class DownloadLifecycleTest {
    @Rule public final com.theskyc.nreader.WorkManagerTestScope workManagerScope = new com.theskyc.nreader.WorkManagerTestScope();
    private Context context;
    private DatabaseHelper database;
    private File root;

    @Before
    public void setUp() throws IOException {
        context = RuntimeEnvironment.getApplication();
        android.provider.Settings.Global.putInt(context.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, 1);
        context.deleteDatabase("Entries.db");
        database = new DatabaseHelper(context);
        database.getWritableDatabase();
        Global.initFromShared(context);
        root = Files.createTempDirectory(context.getCacheDir().toPath(), "download-test").toFile();
        Global.DOWNLOADFOLDER = root;
    }

    @After
    public void tearDown() throws IOException {
        DownloadTaskStore.restore(null, () -> { });
        database.close();
        Global.client = null;
        Global.recursiveDelete(root);
        Global.DOWNLOADFOLDER = null;
    }

    @Test
    public void stopBeforeActivationDoesNotStartARequest() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            calls.incrementAndGet();
            throw new IOException("Unexpected request");
        }).build();
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Test", null, 123);
        CountDownLatch atActivation = new CountDownLatch(1);
        CountDownLatch continueActivation = new CountDownLatch(1);
        AtomicBoolean stopped = new AtomicBoolean();
        Thread worker = new Thread(() -> downloader.runDownload(() -> {
            atActivation.countDown();
            try {
                if (!continueActivation.await(5, TimeUnit.SECONDS)) return true;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return true;
            }
            return stopped.get();
        }));
        worker.start();
        try {
            assertTrue(atActivation.await(5, TimeUnit.SECONDS));
            stopped.set(true);
            Thread callback = new Thread(downloader::requeueIfRunning);
            callback.start();
            continueActivation.countDown();
            callback.join(5000);
            assertFalse(callback.isAlive());
            worker.join(5000);
            assertFalse(worker.isAlive());
            assertEquals(0, calls.get());
            assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
        } finally {
            continueActivation.countDown();
            worker.join(5000);
        }
    }

    @Test
    public void pageDownloadRejectsSymlinkedTemporaryFile() throws Exception {
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Symlink page", null, 126);
        File pageFolder = new File(root, "symlink-page");
        assertTrue(pageFolder.mkdirs());
        File externalTarget = new File(root, "external-page.bin");
        byte[] original = new byte[]{4, 5, 6};
        Files.write(externalTarget.toPath(), original);
        File temporary = new File(pageFolder, "001.png.part");
        try {
            Files.createSymbolicLink(temporary.toPath(), externalTarget.toPath());
        } catch (UnsupportedOperationException | IOException | SecurityException exception) {
            Assume.assumeTrue("Symbolic links are unavailable", false);
            return;
        }
        org.robolectric.util.ReflectionHelpers.setField(downloader, "folder", pageFolder);
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            calls.incrementAndGet();
            throw new IOException("Unexpected request");
        }).build();

        boolean saved = org.robolectric.util.ReflectionHelpers.callInstanceMethod(downloader, "savePage",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(GalleryDownloaderV2.PageContainer.class,
                new GalleryDownloaderV2.PageContainer(1, android.net.Uri.parse("https://example.invalid/1.png"))));

        assertFalse(saved);
        assertEquals(DownloadFailure.STORAGE, downloader.getFailure());
        assertEquals(0, calls.get());
        assertTrue(Files.isSymbolicLink(temporary.toPath()));
        assertArrayEquals(original, Files.readAllBytes(externalTarget.toPath()));
    }

    @Test
    public void ordinaryPageDownloadDoesNotOverwriteValidTargetCreatedDuringRequest() throws Exception {
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Racing page", null, 127);
        File pageFolder = new File(root, "racing-page");
        assertTrue(pageFolder.mkdirs());
        org.robolectric.util.ReflectionHelpers.setField(downloader, "folder", pageFolder);
        org.robolectric.util.ReflectionHelpers.setField(downloader, "status", GalleryDownloaderV2.Status.DOWNLOADING);
        byte[] existing = encodedPixel(0xffff0000);
        byte[] response = encodedPixel(0xff0000ff);
        File target = new File(pageFolder, "001.png");
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            Files.write(target.toPath(), existing);
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(ResponseBody.create(null, response)).build();
        }).build();

        boolean saved = org.robolectric.util.ReflectionHelpers.callInstanceMethod(downloader, "savePage",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(GalleryDownloaderV2.PageContainer.class,
                new GalleryDownloaderV2.PageContainer(1, android.net.Uri.parse("https://example.invalid/1.png"))));

        assertTrue(saved);
        assertArrayEquals(existing, Files.readAllBytes(target.toPath()));
    }

    private static byte[] encodedPixel(int color) {
        Bitmap bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        bitmap.setPixel(0, 0, color);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
        bitmap.recycle();
        return output.toByteArray();
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void repairPreservesHealthyAlternatePageCreatedDuringRequest() throws Exception {
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Repair race", null, 128);
        File pageFolder = new File(root, "repair-race");
        assertTrue(pageFolder.mkdirs());
        Files.write(new File(pageFolder, ".128").toPath(), new byte[0]);
        org.robolectric.util.ReflectionHelpers.setField(downloader, "folder", pageFolder);
        org.robolectric.util.ReflectionHelpers.setField(downloader, "repairPages", java.util.Collections.singletonList(1));
        org.robolectric.util.ReflectionHelpers.setField(downloader, "status", GalleryDownloaderV2.Status.DOWNLOADING);
        downloader.setRepairTarget(new com.theskyc.nreader.files.DownloadRepairTarget(pageFolder, 128));
        byte[] existing = encodedPixel(0xffff0000);
        byte[] response = encodedPixel(0xff0000ff);
        File recovered = new File(pageFolder, "1.webp");
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            Files.write(recovered.toPath(), existing);
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(ResponseBody.create(null, response)).build();
        }).build();
        boolean saved = org.robolectric.util.ReflectionHelpers.callInstanceMethod(downloader, "savePage",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(GalleryDownloaderV2.PageContainer.class,
                new GalleryDownloaderV2.PageContainer(1, android.net.Uri.parse("https://example.invalid/1.png"))));
        assertTrue(saved);
        assertArrayEquals(existing, Files.readAllBytes(recovered.toPath()));
        assertFalse(new File(pageFolder, "001.png").exists());
        assertFalse(new File(pageFolder, "001.png.part").exists());
    }

    @Test
    public void verifiedRetryRecoveryIgnoresWallClockAndRebasesOnReboot() {
        android.provider.Settings.Global.putInt(context.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, 21);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "60")
                .body(ResponseBody.create(null, "{}")).build()).build();
        GalleryDownloaderV2 original = new GalleryDownloaderV2(context, "Clock test", null, 123);
        original.enablePersistence();
        assertTrue(original.createNow());
        original.runDownload();
        android.content.ContentValues stored = original.snapshot();
        stored.put("retry_at", 1L);
        assertTrue(DownloadTaskStore.saveNow(DownloadTaskStore.generation(), stored));
        GalleryDownloaderV2 sameBoot = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 123).findFirst().get().downloader();
        assertTrue(sameBoot.isWaitingForRetry());
        assertEquals(stored.getAsLong("retry_elapsed_deadline"), sameBoot.snapshot().getAsLong("retry_elapsed_deadline"));
        android.provider.Settings.Global.putInt(context.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, 22);
        try {
            DownloadTaskStore.restore(null, () -> { });
        } catch (IOException exception) {
            throw new AssertionError(exception);
        }
        DownloadTaskStore.loadIntoQueue(context);
        GalleryDownloaderV2 rebooted = DownloadQueue.getDownloaders().stream()
            .filter(task -> task.getId() == 123).findFirst().get();
        android.content.ContentValues rebased = rebooted.snapshot();
        assertEquals(22, rebased.getAsInteger("retry_boot").intValue());
        assertTrue(rebooted.retryWaitMillis() > 59000);
        GalleryDownloaderV2 again = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 123).findFirst().get().downloader();
        assertEquals(rebased.getAsLong("retry_elapsed_deadline"), again.snapshot().getAsLong("retry_elapsed_deadline"));
    }

    @Test
    public void rebootPersistsRetryClockForPausedAndFailedTasks() throws IOException {
        android.provider.Settings.Global.putInt(context.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, 31);
        RetryClockIdentity.Identity identity = RetryClockIdentity.read(context);
        assertNotNull(identity);
        for (String state : new String[]{"PAUSED", "FAILED"}) {
            int id = state.equals("PAUSED") ? 124 : 125;
            GalleryDownloaderV2 task = new GalleryDownloaderV2(context, "Clock test", null, id);
            task.enablePersistence();
            android.content.ContentValues saved = task.snapshot();
            long started = android.os.SystemClock.elapsedRealtime();
            saved.put("state", state);
            saved.put("retry_at", System.currentTimeMillis() + 60000);
            saved.put("retry_duration", 60000);
            saved.put("retry_elapsed_start", started);
            saved.put("retry_elapsed_deadline", started + 60000);
            saved.put("retry_boot", identity.boot);
            saved.put("retry_installation", identity.installation);
            assertTrue(DownloadTaskStore.createNow(DownloadTaskStore.generation(), saved));
        }
        android.provider.Settings.Global.putInt(context.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, 32);
        DownloadTaskStore.restore(null, () -> { });
        DownloadTaskStore.loadIntoQueue(context);
        java.util.List<GalleryDownloaderV2> first = DownloadQueue.getDownloaders();
        for (GalleryDownloaderV2 task : first) {
            int id = task.getId();
            if (id != 124 && id != 125) continue;
            android.content.ContentValues rebased = task.snapshot();
            assertEquals(id == 124 ? "PAUSED" : "FAILED", rebased.getAsString("state"));
            assertEquals(32, rebased.getAsInteger("retry_boot").intValue());
            try (android.database.Cursor cursor = database.getReadableDatabase().query(
                    DownloadTaskStore.TABLE_NAME, new String[]{"retry_boot", "retry_elapsed_deadline"},
                    "id_gallery=?", new String[]{Integer.toString(id)}, null, null, null)) {
                assertTrue(cursor.moveToFirst());
                assertEquals(32, cursor.getInt(0));
                assertEquals(rebased.getAsLong("retry_elapsed_deadline").longValue(), cursor.getLong(1));
            }
        }
    }

    @Test
    public void queueRecoveryReturnsUnfinishedAttemptToBudget() throws IOException {
        for (int kind = 1; kind <= 2; kind++) {
            GalleryDownloaderV2 task = new GalleryDownloaderV2(context, "Interrupted", null, 140 + kind);
            task.enablePersistence();
            android.content.ContentValues saved = task.snapshot();
            saved.put("state", kind == 1 ? "DOWNLOADING" : "PAUSED");
            saved.put("metadata_attempts", kind == 1 ? 4 : 0);
            saved.put("page_attempts", kind == 2 ? 4 : 0);
            saved.put("page_number", kind == 2 ? 3 : -1);
            saved.put("attempt_in_flight", kind);
            assertTrue(DownloadTaskStore.createNow(DownloadTaskStore.generation(), saved));
        }
        DownloadTaskStore.restore(null, () -> { });
        DownloadTaskStore.loadIntoQueue(context);
        try (android.database.Cursor cursor = database.getReadableDatabase().query(
                DownloadTaskStore.TABLE_NAME, new String[]{"state", "metadata_attempts", "page_attempts", "attempt_in_flight"},
                "id_gallery IN (141,142)", null, null, null, "id_gallery")) {
            assertTrue(cursor.moveToFirst());
            assertEquals("NOT_STARTED", cursor.getString(0));
            assertEquals(3, cursor.getInt(1));
            assertEquals(0, cursor.getInt(3));
            assertTrue(cursor.moveToNext());
            assertEquals("PAUSED", cursor.getString(0));
            assertEquals(3, cursor.getInt(2));
            assertEquals(0, cursor.getInt(3));
        }
        DownloadTaskStore.restore(null, () -> { });
        DownloadTaskStore.loadIntoQueue(context);
        try (android.database.Cursor cursor = database.getReadableDatabase().rawQuery(
                "SELECT metadata_attempts, page_attempts FROM DownloadTasks WHERE id_gallery IN (141,142) ORDER BY id_gallery", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals(3, cursor.getInt(0));
            assertTrue(cursor.moveToNext());
            assertEquals(3, cursor.getInt(1));
        }
    }

    @Test
    public void retryClockEvidenceSurvivesTaskReload() {
        android.provider.Settings.Global.putInt(context.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, 17);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "60")
                .body(ResponseBody.create(null, "{}")).build()).build();
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Clock test", null, 123);
        downloader.enablePersistence();
        assertTrue(downloader.createNow());
        downloader.runDownload();
        android.content.ContentValues original = downloader.snapshot();
        assertEquals(17, original.getAsInteger("retry_boot").intValue());
        assertNotNull(original.getAsString("retry_installation"));
        assertTrue(original.getAsLong("retry_duration") >= 60000);
        assertEquals(original.getAsLong("retry_elapsed_start") + original.getAsLong("retry_duration"),
            original.getAsLong("retry_elapsed_deadline").longValue());
        GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 123)
            .findFirst().orElseThrow(AssertionError::new).downloader();
        android.content.ContentValues afterReload = restored.snapshot();
        assertEquals(original.getAsLong("retry_duration"), afterReload.getAsLong("retry_duration"));
        assertEquals(original.getAsLong("retry_elapsed_start"), afterReload.getAsLong("retry_elapsed_start"));
        assertEquals(original.getAsLong("retry_elapsed_deadline"), afterReload.getAsLong("retry_elapsed_deadline"));
        assertEquals(original.getAsString("retry_installation"), afterReload.getAsString("retry_installation"));
        assertTrue(restored.persistNow());
        GalleryDownloaderV2 restoredAgain = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 123)
            .findFirst().orElseThrow(AssertionError::new).downloader();
        assertEquals(original.getAsLong("retry_elapsed_deadline"), restoredAgain.snapshot().getAsLong("retry_elapsed_deadline"));
    }

    @Test
    public void longRateLimitPersistsDeadlineAndRejectsEarlyManualRetry() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            calls.incrementAndGet();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "60")
                .body(ResponseBody.create(null, "{}")).build();
        }).build();
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Test", null, 123);
        downloader.enablePersistence();
        assertTrue(downloader.createNow());
        long before = System.currentTimeMillis();
        downloader.runDownload();
        assertEquals(1, calls.get());
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
        assertEquals(DownloadFailure.RATE_LIMIT, downloader.getFailure());
        assertFalse(downloader.canBeFetched());
        CountDownLatch stored = new CountDownLatch(1);
        DownloadTaskStore.execute(stored::countDown);
        assertTrue(stored.await(5, TimeUnit.SECONDS));
        GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 123)
            .findFirst().orElseThrow(AssertionError::new).downloader();
        assertTrue(restored.snapshot().getAsLong("retry_at") >= before + 60000);
        restored.retry();
        restored.runDownload();
        assertEquals(1, calls.get());
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, restored.getStatus());
    }

    @Test
    public void apiLimiterDelaySurvivesRestoreAndPreventsEarlyRetry() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            calls.incrementAndGet();
            throw new com.theskyc.nreader.api.ApiRateLimitException(60001);
        }).build();
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Test", null, 123);
        downloader.enablePersistence();
        assertTrue(downloader.createNow());
        long before = System.currentTimeMillis();
        downloader.runDownload();
        assertEquals(DownloadFailure.RATE_LIMIT, downloader.getFailure());
        assertTrue(downloader.snapshot().getAsLong("retry_at") >= before + 60001);
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
        CountDownLatch stored = new CountDownLatch(1);
        DownloadTaskStore.execute(stored::countDown);
        assertTrue(stored.await(5, TimeUnit.SECONDS));
        GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 123)
            .findFirst().orElseThrow(AssertionError::new).downloader();
        assertEquals(DownloadFailure.RATE_LIMIT, restored.getFailure());
        assertTrue(restored.snapshot().getAsLong("retry_at") >= before + 60001);
        restored.retry();
        restored.runDownload();
        assertEquals(1, calls.get());
    }

    @Test
    public void localLimiterWithoutNetworkExchangeReturnsReservedAttempt() throws Exception {
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            throw new com.theskyc.nreader.api.ApiRateLimitException(60000, true);
        }).build();
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Test", null, 123);
        org.robolectric.util.ReflectionHelpers.setField(downloader, "metadataAttempts", 3);
        downloader.enablePersistence();
        assertTrue(downloader.createNow());
        downloader.runDownload();
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
        assertEquals(DownloadFailure.RATE_LIMIT, downloader.getFailure());
        assertEquals(3, downloader.snapshot().getAsInteger("metadata_attempts").intValue());
        assertTrue(downloader.isWaitingForRetry());
        GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 123)
            .findFirst().orElseThrow(AssertionError::new).downloader();
        assertEquals(3, restored.snapshot().getAsInteger("metadata_attempts").intValue());
    }

    @Test
    public void localLimiterAfterRedirectKeepsAttemptCharged() throws Exception {
        try (java.net.ServerSocket server = new java.net.ServerSocket(0, 1,
                java.net.InetAddress.getByName("127.0.0.1"))) {
            Thread responder = new Thread(() -> {
                try (java.net.Socket socket = server.accept()) {
                    socket.setSoTimeout(5000);
                    java.io.BufferedReader input = new java.io.BufferedReader(new java.io.InputStreamReader(
                        socket.getInputStream(), java.nio.charset.StandardCharsets.US_ASCII));
                    while (true) {
                        String line = input.readLine();
                        if (line == null || line.isEmpty()) break;
                    }
                    socket.getOutputStream().write(("HTTP/1.1 302 Found\r\nLocation: /next\r\n"
                        + "Content-Length: 0\r\nConnection: close\r\n\r\n")
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                } catch (java.io.IOException error) {
                    throw new RuntimeException(error);
                }
            });
            responder.start();
            AtomicInteger exchanges = new AtomicInteger();
            String fixture = "http://127.0.0.1:" + server.getLocalPort() + "/first";
            Global.client = new OkHttpClient.Builder()
                .addInterceptor(chain -> chain.proceed(chain.request().newBuilder().url(fixture).build()))
                .addNetworkInterceptor(chain -> {
                    if (exchanges.incrementAndGet() == 2)
                        throw new com.theskyc.nreader.api.ApiRateLimitException(60000, true);
                    return chain.proceed(chain.request());
                }).build();
            GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Test", null, 123);
            org.robolectric.util.ReflectionHelpers.setField(downloader, "metadataAttempts", 3);
            try {
                downloader.runDownload();
                assertEquals(2, exchanges.get());
                assertEquals(GalleryDownloaderV2.Status.FAILED, downloader.getStatus());
                assertEquals(4, downloader.snapshot().getAsInteger("metadata_attempts").intValue());
                assertEquals(DownloadFailure.RATE_LIMIT, downloader.getFailure());
            } finally {
                responder.join(5000);
            }
            assertFalse(responder.isAlive());
        }
    }

    @Test
    public void rateLimitAtAttemptLimitStillRetainsServerDeadline() {
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "60")
                .body(ResponseBody.create(null, "{}")).build()).build();
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Test", null, 123);
        org.robolectric.util.ReflectionHelpers.setField(downloader, "metadataAttempts", 3);
        long before = System.currentTimeMillis();
        downloader.runDownload();
        assertEquals(GalleryDownloaderV2.Status.FAILED, downloader.getStatus());
        assertTrue(downloader.snapshot().getAsLong("retry_at") >= before + 60000);
        downloader.retry();
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
        assertFalse(downloader.canBeFetched());
        downloader.setStatus(GalleryDownloaderV2.Status.PAUSED);
        org.robolectric.util.ReflectionHelpers.setField(downloader, "retryAt", System.currentTimeMillis() - 1);
        org.robolectric.util.ReflectionHelpers.setField(downloader, "retryElapsedUntil", 0L);
        downloader.retry();
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
    }

    @Test
    public void archiveRateLimitWaitIsPersistedAndAutomaticallyScheduledOnlyOnce() throws Exception {
        Gallery gallery = new Gallery(context, "{\"id\":123,\"num_pages\":1,\"title\":{\"pretty\":\"Archive retry\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Archive retry", null, 123);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(downloader, "setGallery",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Gallery.class, gallery));
        downloader.configureArchiveDownload();
        downloader.enablePersistence();
        assertTrue(downloader.createNow());
        org.robolectric.util.ReflectionHelpers.setField(downloader, "failure", DownloadFailure.RATE_LIMIT);
        org.robolectric.util.ReflectionHelpers.setField(downloader, "retryAfterMillis", 60000L);
        long before = System.currentTimeMillis();

        assertTrue((boolean) org.robolectric.util.ReflectionHelpers.callInstanceMethod(downloader,
            "scheduleArchiveRateLimitRetry"));
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
        assertEquals(GalleryDownloaderV2.ArchivePhase.WAITING_QUOTA, downloader.getArchivePhase());
        assertTrue(downloader.isWaitingForRetry());
        assertTrue(downloader.snapshot().getAsLong("retry_at") >= before + 60000);
        assertEquals(1, downloader.snapshot().getAsInteger("archive_429_retries").intValue());

        CountDownLatch stored = new CountDownLatch(1);
        DownloadTaskStore.execute(stored::countDown);
        assertTrue(stored.await(5, TimeUnit.SECONDS));
        GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 123).findFirst().orElseThrow(AssertionError::new).downloader();
        assertEquals(1, restored.snapshot().getAsInteger("archive_429_retries").intValue());
        assertEquals(GalleryDownloaderV2.ArchivePhase.WAITING_QUOTA, restored.getArchivePhase());
        assertTrue(restored.isWaitingForRetry());

        restored.setStatus(GalleryDownloaderV2.Status.DOWNLOADING);
        org.robolectric.util.ReflectionHelpers.setField(restored, "archivePhase", GalleryDownloaderV2.ArchivePhase.REQUESTING_ARCHIVE);
        org.robolectric.util.ReflectionHelpers.setField(restored, "retryAfterMillis", 60000L);
        assertFalse((boolean) org.robolectric.util.ReflectionHelpers.callInstanceMethod(restored,
            "scheduleArchiveRateLimitRetry"));
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(restored, "fail");
        assertEquals(GalleryDownloaderV2.Status.FAILED, restored.getStatus());
        assertEquals(GalleryDownloaderV2.ArchivePhase.FAILED, restored.getArchivePhase());
        assertEquals(1, restored.snapshot().getAsInteger("archive_429_retries").intValue());
    }

    @Test
    public void successfulMetadataResetsAttemptsForRecovery() throws Exception {
        GalleryDownloaderV2 task = new GalleryDownloaderV2(context, "Metadata recovery", null, 123);
        task.enablePersistence();
        assertTrue(task.createNow());
        org.robolectric.util.ReflectionHelpers.setField(task, "working", true);
        org.robolectric.util.ReflectionHelpers.setField(task, "metadataAttempts", 4);
        Gallery gallery = new Gallery(context, "{\"id\":123,\"num_pages\":1,\"title\":{\"pretty\":\"Metadata recovery\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(task, "setGallery",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Gallery.class, gallery));
        CountDownLatch stored = new CountDownLatch(1);
        DownloadTaskStore.execute(stored::countDown);
        assertTrue(stored.await(5, TimeUnit.SECONDS));

        GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
            .filter(item -> item.downloader().getId() == 123)
            .findFirst().orElseThrow(AssertionError::new).downloader();
        assertEquals(0, restored.snapshot().getAsInteger("metadata_attempts").intValue());
    }

    @Test
    public void pausingRetryWaitDoesNotEraseDeadline() {
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Test", null, 123);
        org.robolectric.util.ReflectionHelpers.setField(downloader, "failure", DownloadFailure.RATE_LIMIT);
        long deadline = System.currentTimeMillis() + 10000;
        org.robolectric.util.ReflectionHelpers.setField(downloader, "retryAt", deadline);
        downloader.setStatus(GalleryDownloaderV2.Status.PAUSED);
        assertEquals(deadline, downloader.snapshot().getAsLong("retry_at").longValue());
        downloader.retry();
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
        assertFalse(downloader.canBeFetched());
    }

    @Test
    public void resumeDuringRetryTransitionPreservesAutomaticAttemptCount() {
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "60")
                .body(ResponseBody.create(null, "{}")).build()).build();
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Test", null, 123);
        java.util.concurrent.atomic.AtomicBoolean resumed = new java.util.concurrent.atomic.AtomicBoolean();
        downloader.addObserver(new DownloadObserver() {
            @Override public void triggerStartDownload(GalleryDownloaderV2 ignored) {}
            @Override public void triggerUpdateProgress(GalleryDownloaderV2 ignored, int reach, int total) {}
            @Override public void triggerEndDownload(GalleryDownloaderV2 ignored) {}
            @Override public void triggerCancelDownload(GalleryDownloaderV2 ignored) {}
            @Override public void triggerPauseDownload(GalleryDownloaderV2 task) {
                if (task.isWaitingForRetry() && resumed.compareAndSet(false, true)) {
                    task.setStatus(GalleryDownloaderV2.Status.PAUSED);
                    task.retry();
                }
            }
        });

        downloader.runDownload();

        assertTrue(resumed.get());
        assertTrue(downloader.isWaitingForRetry());
        assertEquals(1, downloader.snapshot().getAsInteger("metadata_attempts").intValue());
    }

    @Test
    public void advancingWallDeadlineDoesNotBypassElapsedWait() {
        Global.client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "60")
                .body(ResponseBody.create(null, "{}")).build()).build();
        GalleryDownloaderV2 task = new GalleryDownloaderV2(context, "Clock test", null, 123);
        task.runDownload();
        org.robolectric.util.ReflectionHelpers.setField(task, "retryAt", System.currentTimeMillis() - 1);
        assertTrue(task.isWaitingForRetry());
        assertFalse(task.canBeFetched());
    }

    @Test
    public void restoredDeadlineBeyondAutomaticBoundDoesNotSendEarly() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            calls.incrementAndGet();
            throw new IOException("Unexpected request");
        }).build();
        GalleryDownloaderV2 original = new GalleryDownloaderV2(context, "Test", null, 123);
        long deadline = System.currentTimeMillis() + 60000;
        android.content.ContentValues saved = original.snapshot();
        saved.put("state", "DOWNLOADING");
        saved.put("failure", "RATE_LIMIT");
        saved.put("retry_at", deadline);
        assertTrue(DownloadTaskStore.createNow(DownloadTaskStore.generation(), saved));
        GalleryDownloaderV2 downloader = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 123)
            .findFirst().orElseThrow(AssertionError::new).downloader();

        downloader.runDownload();

        assertEquals(0, calls.get());
        assertEquals(GalleryDownloaderV2.Status.FAILED, downloader.getStatus());
        assertEquals(DownloadFailure.RATE_LIMIT, downloader.getFailure());
        assertTrue(downloader.hasUnrepresentableRetry());
        downloader.retry();
        assertEquals(GalleryDownloaderV2.Status.FAILED, downloader.getStatus());
        CountDownLatch stored = new CountDownLatch(1);
        DownloadTaskStore.execute(stored::countDown);
        assertTrue(stored.await(5, TimeUnit.SECONDS));
        GalleryDownloaderV2 persisted = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 123)
            .findFirst().orElseThrow(AssertionError::new).downloader();
        assertEquals(GalleryDownloaderV2.Status.FAILED, persisted.getStatus());
        assertEquals(DownloadFailure.RATE_LIMIT, persisted.getFailure());
        assertTrue(persisted.hasUnrepresentableRetry());
    }

    @Test
    public void queuedManagerKeepsApplicationContextInsteadOfActivity() throws Exception {
        ActivityController<AppCompatActivity> controller =
            Robolectric.buildActivity(AppCompatActivity.class).setup();
        try {
            GalleryDownloaderManager manager = new GalleryDownloaderManager(
                controller.get(), "Test", null, 123);
            java.lang.reflect.Field contextField = GalleryDownloaderManager.class.getDeclaredField("context");
            contextField.setAccessible(true);

            assertSame(context, contextField.get(manager));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void longUnicodeTitlesUseSafeFolderNamesWithoutLosingDisplayTitle() throws Exception {
        String title = "MistakeR ~Jimi de Kyonyuu na Osananajimi o Ero Gal na Kanojo ni Shite Tsuide ni Class no Bijin Gal made Get Shita node Hajimaru Yume no Harem Seikatsu!?~ | MistakeR ~把土气又巨乳的青梅变成色情辣妹女友就连同班的美人辣妹也搞到手了由此开始梦幻的后宫性生活！？～";
        File originalRoot = Global.DOWNLOADFOLDER;
        File shortRoot = new File(System.getProperty("java.io.tmpdir"), "nreader-d");
        Global.DOWNLOADFOLDER = shortRoot;
        try {
            Gallery gallery = new Gallery(context, "{\"id\":679181,\"num_pages\":1,\"title\":{\"pretty\":\""
                + title.replace("\\", "\\\\").replace("\"", "\\\"") + "\"},"
                + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
            GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, gallery, 0, 0);

            downloader.initDownload();

            assertEquals(title, downloader.getTitle());
            assertTrue(StandardCharsets.UTF_8.encode(downloader.getPathTitle()).remaining() <= 200);
            assertTrue(downloader.getFolder().isDirectory());
        } finally {
            Global.recursiveDelete(shortRoot);
            Global.DOWNLOADFOLDER = originalRoot;
        }
    }

    @Test
    public void pauseCancelsMetadataAndImmediateResumeIsRemembered() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch canceled = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            started.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.yield();
            if (chain.call().isCanceled()) canceled.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Request timed out");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            throw new IOException("Canceled test request");
        }).build();
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Test", null, 123);
        Thread worker = new Thread(downloader::runDownload);
        worker.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            downloader.setStatus(GalleryDownloaderV2.Status.PAUSED);
            assertTrue(canceled.await(5, TimeUnit.SECONDS));
            downloader.retry();
            assertEquals("NOT_STARTED", downloader.snapshot().getAsString("state"));
        } finally {
            release.countDown();
            worker.join(5000);
        }
        assertFalse(worker.isAlive());
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
        assertTrue(downloader.canBeFetched());
    }

    @Test
    public void stoppingKeepsOrDeletesFilesWithoutRemovingPersonalState() throws Exception {
        Gallery gallery = new Gallery(null, "{\"id\":123,\"num_pages\":1,\"title\":{\"pretty\":\"Test gallery\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        Queries.ResumeTable.insert(123, 1);
        Queries.ReadingProgressTable.insert(123, new ReadingPosition(1, 0));
        Queries.FavoriteTable.addFavorite(gallery);
        for (boolean delete : new boolean[]{false, true}) {
            GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, gallery, 0, 0);
            downloader.initDownload();
            File page = new File(downloader.getFolder(), "001.png");
            Files.write(page.toPath(), new byte[]{1, 2, 3});
            CountDownLatch stopped = new CountDownLatch(1);
            downloader.addObserver(new DownloadObserver() {
                @Override public void triggerStartDownload(GalleryDownloaderV2 ignored) {}
                @Override public void triggerUpdateProgress(GalleryDownloaderV2 ignored, int reach, int total) {}
                @Override public void triggerEndDownload(GalleryDownloaderV2 ignored) {}
                @Override public void triggerPauseDownload(GalleryDownloaderV2 ignored) {}
                @Override public void triggerCancelDownload(GalleryDownloaderV2 ignored) { stopped.countDown(); }
            });
            downloader.cancel(delete);
            assertTrue(stopped.await(5, TimeUnit.SECONDS));
            assertEquals(!delete, page.exists());
            assertTrue(Queries.FavoriteTable.isFavorite(123));
            assertEquals(1, Queries.ResumeTable.pageFromId(123));
            assertNotNull(Queries.ReadingProgressTable.fromId(123));
        }
    }

    @Test
    public void stoppingAndDeletingUnsettledArchivesCleansStagingAndKeepsExistingPages() throws Exception {
        for (int id : new int[]{140, 141, 142}) {
            Gallery gallery = new Gallery(context, "{\"id\":" + id + ",\"num_pages\":1,\"title\":{\"pretty\":\"Archive " + id + "\"},"
                + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
            GalleryDownloaderManager manager = new GalleryDownloaderManager(context, gallery, 0, 0, true);
            assertTrue(DownloadQueue.add(manager));
            GalleryDownloaderV2 task = manager.downloader();
            String taskId = task.snapshot().getAsString("task_id");
            long generation = DownloadTaskStore.generation();
            String binding = "0123456789abcdef0123456789abcdef";
            String attempt = DownloadTaskStore.beginArchiveAttempt(generation, id, taskId, binding);
            assertNotNull(attempt);
            assertTrue(DownloadTaskStore.updateArchivePhase(generation, id, taskId, attempt, binding,
                "TRANSFERRING", 0, 1, task.getArchiveStaging()));
            assertTrue(DownloadTaskStore.markArchiveOutcomeUnknown(generation, id, taskId, attempt));
            File staging = ArchiveTransferClient.stagingDirectory(root, task.getArchiveStaging());
            Files.write(new File(staging, "archive.zip.part").toPath(), new byte[]{1});
            File existing = new File(root, gallery.getPathTitle());
            assertTrue(existing.mkdirs());
            assertTrue(new File(existing, "." + id).createNewFile());
            File existingPage = new File(existing, "1.png");
            Files.write(existingPage.toPath(), new byte[]{2});

            if (id == 142) {
                assertTrue(DownloadTaskStore.markArchiveCancellation(generation, id, taskId));
                DownloadTaskStore.restore(null, () -> { });
                DownloadTaskStore.loadIntoQueue(context);
                assertNull(DownloadQueue.fetch());
            } else if (id == 141) {
                DownloadQueue.remove(task, true);
            } else {
                StoppedDownload stopped = DownloadQueue.stopForUndo(task);
                assertNotNull(stopped);
                stopped.dismiss();
            }
            ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
                GalleryDownloaderV2.class, "cleanupExecutor");
            cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
            assertFalse("Archive staging remains for gallery " + id, staging.exists());
            assertArrayEquals(new byte[]{2}, Files.readAllBytes(existingPage.toPath()));
            assertTrue(DownloadQueue.getDownloaders().isEmpty());
            assertTrue(DownloadTaskStore.load(context).isEmpty());
        }
    }

    @Test
    public void undoingStopResumesRangeAndSkipsCompletedPages() throws Exception {
        Gallery gallery = new Gallery(null, "{\"id\":126,\"num_pages\":2,\"title\":{\"pretty\":\"Resume test\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1},"
            + "{\"path\":\"galleries/1/2.png\",\"width\":1,\"height\":1}]}", null, false);
        GalleryDownloaderV2 stopped = new GalleryDownloaderV2(context, gallery, 0, 1);
        stopped.initDownload();
        byte[] image = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a9ZkAAAAASUVORK5CYII=");
        File completedPage = new File(stopped.getFolder(), "001.png");
        Files.write(completedPage.toPath(), image);
        CountDownLatch stoppedSignal = new CountDownLatch(1);
        stopped.addObserver(new DownloadObserver() {
            @Override public void triggerStartDownload(GalleryDownloaderV2 ignored) {}
            @Override public void triggerUpdateProgress(GalleryDownloaderV2 ignored, int reach, int total) {}
            @Override public void triggerEndDownload(GalleryDownloaderV2 ignored) {}
            @Override public void triggerPauseDownload(GalleryDownloaderV2 ignored) {}
            @Override public void triggerCancelDownload(GalleryDownloaderV2 ignored) { stoppedSignal.countDown(); }
        });
        stopped.cancel(false);
        assertTrue(stoppedSignal.await(5, TimeUnit.SECONDS));
        assertTrue(completedPage.exists());

        GalleryDownloaderV2 resumed = new GalleryDownloaderV2(context, gallery, 0, 1);
        resumed.initDownload();
        assertEquals(50, resumed.getPercentage());
        assertTrue(completedPage.exists());
        assertEquals(0, resumed.getStart());
        assertEquals(1, resumed.getEnd());
    }

    @Test
    public void delayedCleanupDoesNotDeleteAReplacementDownloadsFiles() throws Exception {
        Gallery gallery = new Gallery(null, "{\"id\":127,\"num_pages\":1,\"title\":{\"pretty\":\"Restart test\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        GalleryDownloaderManager original = new GalleryDownloaderManager(context, gallery, 0, 0);
        assertTrue(DownloadQueue.add(original));
        GalleryDownloaderV2 stopped = original.downloader();
        stopped.initDownload();
        File page = new File(stopped.getFolder(), "001.png");
        Files.write(page.toPath(), new byte[]{1});
        CountDownLatch canceled = new CountDownLatch(1);
        stopped.cancel(false);
        ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
            GalleryDownloaderV2.class, "cleanupExecutor");
        cleanup.submit(canceled::countDown);
        assertTrue(canceled.await(5, TimeUnit.SECONDS));
        CountDownLatch stored = new CountDownLatch(1);
        DownloadTaskStore.execute(stored::countDown);
        assertTrue(stored.await(5, TimeUnit.SECONDS));

        GalleryDownloaderManager replacement = new GalleryDownloaderManager(context, gallery, 0, 0);
        try {
            assertTrue(DownloadQueue.add(replacement));
            replacement.downloader().initDownload();
            Files.write(page.toPath(), new byte[]{2});
            DownloadQueue.remove(replacement.downloader(), false);
            stopped.deleteLocalFiles();
            cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);

            assertArrayEquals(new byte[]{2}, Files.readAllBytes(page.toPath()));
        } finally {
            DownloadQueue.remove(replacement.downloader(), false);
        }
    }

    @Test
    public void delayedCleanupDeletesStoppedDownloadWhenNotUndone() throws Exception {
        GalleryDownloaderV2 stopped = new GalleryDownloaderV2(context, "Cleanup test", null, 128);
        File folder = new File(root, "[128] Cleanup test");
        assertTrue(folder.mkdirs());
        File page = new File(folder, "001.png");
        Files.write(page.toPath(), new byte[]{1});
        org.robolectric.util.ReflectionHelpers.setField(stopped, "folder", folder);
        stopped.cancel(false);
        stopped.deleteLocalFiles();
        ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
            GalleryDownloaderV2.class, "cleanupExecutor");
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        assertFalse(page.exists());
    }

    @Test
    public void stoppedHandleDeletesFilesWhenDismissedBeforeCancellationFinishes() throws Exception {
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, "Stopped handle", null, 132);
        assertTrue(DownloadQueue.add(manager));
        File folder = new File(root, "[132] Stopped handle");
        assertTrue(folder.mkdirs());
        File page = new File(folder, "001.png");
        Files.write(page.toPath(), new byte[]{1});
        org.robolectric.util.ReflectionHelpers.setField(manager.downloader(), "folder", folder);
        ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
            GalleryDownloaderV2.class, "cleanupExecutor");
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        cleanup.execute(() -> {
            blocked.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            assertTrue(blocked.await(5, TimeUnit.SECONDS));
            StoppedDownload stopped = DownloadQueue.stopForUndo(manager.downloader());
            assertNotNull(stopped);
            stopped.dismiss();
            stopped.dismiss();
            assertTrue(page.exists());
        } finally {
            release.countDown();
        }
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        assertFalse(page.exists());
    }

    @Test
    public void dismissingStoppedRepairNeverDeletesExistingFiles() throws Exception {
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, "Repair handle", null, 133);
        File folder = new File(root, "[133] Repair handle");
        assertTrue(folder.mkdirs());
        File page = new File(folder, "001.png");
        Files.write(page.toPath(), new byte[]{1});
        manager.downloader().configureRepair(folder, java.util.Collections.singletonList(0));
        assertTrue(DownloadQueue.add(manager));
        StoppedDownload stopped = DownloadQueue.stopForUndo(manager.downloader());
        assertNotNull(stopped);
        stopped.dismiss();
        ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
            GalleryDownloaderV2.class, "cleanupExecutor");
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        assertTrue(page.exists());
    }

    @Test
    public void dismissingOldStoppedHandleDoesNotDeleteReplacementFiles() throws Exception {
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, "Handle replacement", null, 138);
        assertTrue(DownloadQueue.add(manager));
        File folder = new File(root, "[138] Handle replacement");
        assertTrue(folder.mkdirs());
        File page = new File(folder, "001.png");
        Files.write(page.toPath(), new byte[]{1});
        org.robolectric.util.ReflectionHelpers.setField(manager.downloader(), "folder", folder);
        StoppedDownload stopped = DownloadQueue.stopForUndo(manager.downloader());
        assertNotNull(stopped);
        ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
            GalleryDownloaderV2.class, "cleanupExecutor");
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        CountDownLatch removed = new CountDownLatch(1);
        DownloadTaskStore.execute(removed::countDown);
        assertTrue(removed.await(5, TimeUnit.SECONDS));
        GalleryDownloaderManager replacement = new GalleryDownloaderManager(context, "Handle replacement", null, 138);
        try {
            assertTrue(DownloadQueue.add(replacement));
            Files.write(page.toPath(), new byte[]{2});
            stopped.dismiss();
            cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
            assertArrayEquals(new byte[]{2}, Files.readAllBytes(page.toPath()));
        } finally {
            DownloadQueue.remove(replacement.downloader(), false);
        }
    }

    @Test
    public void undoingStoppedHandlePreservesFilesAndRestoresRequestedRange() throws Exception {
        ExecutorService workExecutor = java.util.concurrent.Executors.newFixedThreadPool(2);
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(context,
            new androidx.work.Configuration.Builder().setExecutor(workExecutor).build(),
            androidx.work.testing.WorkManagerTestInitHelper.ExecutorsMode.PRESERVE_EXECUTORS);
        java.util.concurrent.locks.ReentrantLock workerLock = org.robolectric.util.ReflectionHelpers.getStaticField(
            DownloadGalleryV2.class, "lock");
        workerLock.lock();
        Gallery gallery = new Gallery(null, "{\"id\":134,\"num_pages\":2,\"title\":{\"pretty\":\"Undo handle\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\"},{\"path\":\"galleries/1/2.png\"}]}", null, false);
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, gallery, 1, 1);
        assertTrue(DownloadQueue.add(manager));
        File folder = new File(root, "[134] Undo handle");
        assertTrue(folder.mkdirs());
        File page = new File(folder, "001.png");
        Files.write(page.toPath(), new byte[]{1});
        org.robolectric.util.ReflectionHelpers.setField(manager.downloader(), "folder", folder);
        ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
            GalleryDownloaderV2.class, "cleanupExecutor");
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        cleanup.execute(() -> {
            blocked.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        ActivityController<com.theskyc.nreader.components.feedback.FeedbackHostLifecycleTest.TestFeedbackActivity> host =
            Robolectric.buildActivity(com.theskyc.nreader.components.feedback.FeedbackHostLifecycleTest.TestFeedbackActivity.class).setup();
        try {
            assertTrue(blocked.await(5, TimeUnit.SECONDS));
            StoppedDownload stopped = DownloadQueue.stopForUndo(manager.downloader());
            assertNotNull(stopped);
            stopped.undo(host.get());
            stopped.dismiss();
        } finally {
            release.countDown();
        }
        try {
            cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
            cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
            CountDownLatch stored = new CountDownLatch(1);
            DownloadTaskStore.execute(stored::countDown);
            assertTrue(stored.await(5, TimeUnit.SECONDS));
            assertTrue(page.exists());
            GalleryDownloaderV2 replacement = DownloadQueue.getDownloaders().stream()
                .filter(task -> task.getId() == 134).findFirst().orElse(null);
            assertNotNull(replacement);
            assertEquals(1, replacement.getStart());
            assertEquals(1, replacement.getEnd());
            DownloadQueue.remove(replacement, false);
        } finally {
            host.pause().stop().destroy();
            workerLock.unlock();
            workExecutor.shutdownNow();
        }
    }

    @Test
    public void backupRestoreDiscardsUndoAlreadyWaitingToEnterQueue() throws Exception {
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, "Stale undo", null, 139);
        assertTrue(DownloadQueue.add(manager));
        StoppedDownload stopped = DownloadQueue.stopForUndo(manager.downloader());
        assertNotNull(stopped);
        ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
            GalleryDownloaderV2.class, "cleanupExecutor");
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        DownloadTaskStore.execute(() -> {
            blocked.countDown();
            try {
                release.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        ActivityController<com.theskyc.nreader.components.feedback.FeedbackHostLifecycleTest.TestFeedbackActivity> host =
            Robolectric.buildActivity(com.theskyc.nreader.components.feedback.FeedbackHostLifecycleTest.TestFeedbackActivity.class).setup();
        GalleryDownloaderManager restored = null;
        try {
            assertTrue(blocked.await(5, TimeUnit.SECONDS));
            stopped.undo(host.get());
            cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
            DownloadTaskStore.restore(null, () -> { });
            restored = new GalleryDownloaderManager(context, "Restored task", null, 139);
            restored.downloader().setStatus(GalleryDownloaderV2.Status.PAUSED);
            assertTrue(DownloadQueue.add(restored));
            release.countDown();
            CountDownLatch drained = new CountDownLatch(1);
            DownloadTaskStore.execute(drained::countDown);
            assertTrue(drained.await(5, TimeUnit.SECONDS));
            assertEquals(GalleryDownloaderV2.Status.PAUSED, restored.downloader().getStatus());
        } finally {
            release.countDown();
            if (restored != null) DownloadQueue.remove(restored.downloader(), false);
            host.pause().stop().destroy();
        }
    }

    @Test
    public void restoringSameGalleryInvalidatesItsPendingDeletion() throws Exception {
        GalleryDownloaderV2 stopped = new GalleryDownloaderV2(context, "Restore test", null, 131);
        File folder = new File(root, "[131] Restore test");
        assertTrue(folder.mkdirs());
        File page = new File(folder, "001.png");
        Files.write(page.toPath(), new byte[]{1});
        org.robolectric.util.ReflectionHelpers.setField(stopped, "folder", folder);
        stopped.cancel(false);
        ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
            GalleryDownloaderV2.class, "cleanupExecutor");
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        GalleryDownloaderManager restored = new GalleryDownloaderManager(context, "Restore test", null, 131);
        try {
            DownloadQueue.addRestored(restored);
            stopped.deleteLocalFiles();
            cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
            assertTrue(page.exists());
        } finally {
            DownloadQueue.remove(restored.downloader(), false);
        }
    }

    @Test
    public void undoBeforeDelayedCleanupPreservesStoppedFiles() throws Exception {
        GalleryDownloaderV2 stopped = new GalleryDownloaderV2(context, "Undo test", null, 129);
        File folder = new File(root, "[129] Undo test");
        assertTrue(folder.mkdirs());
        File page = new File(folder, "001.png");
        Files.write(page.toPath(), new byte[]{1});
        org.robolectric.util.ReflectionHelpers.setField(stopped, "folder", folder);
        CountDownLatch undone = new CountDownLatch(1);
        stopped.cancel(false);
        stopped.cancel(false, undone::countDown);
        stopped.deleteLocalFiles();
        assertTrue(undone.await(5, TimeUnit.SECONDS));
        ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
            GalleryDownloaderV2.class, "cleanupExecutor");
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        assertTrue(page.exists());
    }

    @Test
    public void undoInvalidatesDeletionAlreadyWaitingOnCleanupExecutor() throws Exception {
        GalleryDownloaderV2 stopped = new GalleryDownloaderV2(context, "Undo queued test", null, 130);
        File folder = new File(root, "[130] Undo queued test");
        assertTrue(folder.mkdirs());
        File page = new File(folder, "001.png");
        Files.write(page.toPath(), new byte[]{1});
        org.robolectric.util.ReflectionHelpers.setField(stopped, "folder", folder);
        ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
            GalleryDownloaderV2.class, "cleanupExecutor");
        stopped.cancel(false);
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        CountDownLatch blocking = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        cleanup.execute(() -> {
            blocking.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("Cleanup timed out");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError(exception);
            }
        });
        try {
            assertTrue(blocking.await(5, TimeUnit.SECONDS));
            stopped.deleteLocalFiles();
            CountDownLatch undone = new CountDownLatch(1);
            stopped.cancel(false, undone::countDown);
            assertTrue(undone.await(5, TimeUnit.SECONDS));
        } finally {
            release.countDown();
        }
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        assertTrue(page.exists());
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void downloadMetadataPreservesExpectedPagesForLocalVerification() throws Exception {
        Gallery gallery = new Gallery(null, "{\"id\":125,\"num_pages\":2,\"title\":{\"pretty\":\"Metadata test\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1},"
            + "{\"path\":\"galleries/1/2.png\",\"width\":1,\"height\":1}]}", null, false);
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, gallery, 0, 1);
        downloader.initDownload();
        byte[] image = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a9ZkAAAAASUVORK5CYII=");
        Files.write(new File(downloader.getFolder(), "001.png").toPath(), image);
        assertEquals(2, new LocalGallery(downloader.getFolder()).getPageCount());
        assertEquals(LocalDownloadState.PARTIAL, LocalDownloadState.inspect(downloader.getFolder()));
        Files.write(new File(downloader.getFolder(), "002.png").toPath(), image);
        assertEquals(LocalDownloadState.COMPLETE, LocalDownloadState.inspect(downloader.getFolder()));
    }

    @Test
    public void conflictingRangeIsRejectedWithoutChangingTheQueuedTask() throws Exception {
        Gallery gallery = new Gallery(null, "{\"id\":124,\"num_pages\":10,\"title\":{\"pretty\":\"Range test\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        GalleryDownloaderManager first = new GalleryDownloaderManager(context, gallery, 0, 4);
        try {
            assertTrue(DownloadQueue.add(first));
            assertFalse(DownloadQueue.add(new GalleryDownloaderManager(context, gallery, 5, 9)));
            assertEquals(0, first.downloader().getStart());
            assertEquals(4, first.downloader().getEnd());
            assertSame(first, DownloadQueue.fetch());
        } finally {
            DownloadQueue.remove(first.downloader(), false);
        }
    }

    @Test
    public void directDownloadPersistsAnIdOnlyPageTaskWhenTheSavedZipIsUnavailable() throws Exception {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, new Configuration.Builder().build());
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(context, new JSONObject()
            .put("id", 125).put("media_id", "789").put("thumbnail", "abc/1.jpg")
            .put("english_title", "Direct download").put("num_pages", 4));
        DownloadPreferences.setDefaultMethod(context, DownloadPreferences.ZIP);
        DownloadPreferences.setShowOptions(context, false);
        AtomicBoolean stateChanged = new AtomicBoolean();
        Runnable stateListener = () -> stateChanged.set(true);
        GalleryStateRepository.observe(stateListener);
        try {
            DownloadGalleryV2.downloadFullGallery(context, gallery, DownloadPreferences.prefersZip(context));
            DownloadGalleryV2.downloadFullGallery(context, gallery, DownloadPreferences.prefersZip(context));
            CountDownLatch stored = new CountDownLatch(1);
            DownloadTaskStore.execute(stored::countDown);
            assertTrue(stored.await(5, TimeUnit.SECONDS));
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(150, TimeUnit.MILLISECONDS);
            assertTrue(stateChanged.get());
        } finally {
            GalleryStateRepository.removeObserver(stateListener);
        }
        var tasks = DownloadTaskStore.load(context);
        assertEquals(1, tasks.size());
        GalleryDownloaderV2 saved = tasks.get(0).downloader();
        assertEquals(gallery.getId(), saved.getId());
        assertEquals(GalleryDownloaderV2.DownloadMode.PAGES, saved.getDownloadMode());
        assertNull(saved.getGallery());
        assertTrue(DownloadPreferences.prefersZip(context));
        assertFalse(DownloadPreferences.showOptions(context));
    }

    @Test
    public void aQueuedPageTaskCannotSatisfyAnArchiveRequest() throws Exception {
        Gallery gallery = new Gallery(null, "{\"id\":124,\"num_pages\":1,\"title\":{\"pretty\":\"Mode test\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        GalleryDownloaderManager pages = new GalleryDownloaderManager(context, gallery, 0, 0);
        try {
            assertTrue(DownloadQueue.add(pages));
            assertFalse(DownloadQueue.add(new GalleryDownloaderManager(context, gallery, 0, 0, true)));
            assertFalse(DownloadQueue.add(new GalleryDownloaderManager(context, gallery, 0, 0), -1, false));
            assertSame(pages, DownloadQueue.fetch());
        } finally {
            DownloadQueue.remove(pages.downloader(), false);
        }
    }

    @Test
    public void switchingARejectedArchiveReplacesTheExactPersistedTask() throws Exception {
        Gallery gallery = new Gallery(null, "{\"id\":124,\"num_pages\":1,\"title\":{\"pretty\":\"Mode test\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        GalleryDownloaderManager archive = new GalleryDownloaderManager(context, gallery, 0, 0, true);
        GalleryDownloaderManager pages = new GalleryDownloaderManager(context, gallery, 0, 0);
        long generation = DownloadTaskStore.generation();
        try {
            assertTrue(DownloadQueue.add(archive));
            assertFalse(DownloadQueue.replaceRejectedArchive(archive.downloader(), pages));
            org.robolectric.util.ReflectionHelpers.setField(archive.downloader(), "status", GalleryDownloaderV2.Status.FAILED);
            org.robolectric.util.ReflectionHelpers.setField(archive.downloader(), "failure", DownloadFailure.AUTHENTICATION);
            assertTrue(DownloadTaskStore.saveNow(generation, archive.downloader().snapshot()));
            assertTrue(DownloadQueue.replaceRejectedArchive(archive.downloader(), pages));
            assertSame(pages, DownloadQueue.fetch());
            GalleryDownloaderV2 saved = DownloadTaskStore.load(context).get(0).downloader();
            assertEquals(GalleryDownloaderV2.DownloadMode.PAGES, saved.getDownloadMode());
            assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, saved.getStatus());
            assertEquals(pages.downloader().snapshot().getAsString("task_id"), saved.snapshot().getAsString("task_id"));
            assertFalse(DownloadTaskStore.saveNow(generation, archive.downloader().snapshot()));
        } finally {
            DownloadQueue.remove(archive.downloader(), false);
            DownloadQueue.remove(pages.downloader(), false);
        }
    }
}
