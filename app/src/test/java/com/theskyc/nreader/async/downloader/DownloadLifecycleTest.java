// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.app.Application;
import android.content.Context;

import androidx.appcompat.app.AppCompatActivity;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.files.LocalDownloadState;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class DownloadLifecycleTest {
    private Context context;
    private DatabaseHelper database;
    private File root;

    @Before
    public void setUp() throws IOException {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("Entries.db");
        database = new DatabaseHelper(context);
        database.getWritableDatabase();
        Global.initFromShared(context);
        root = Files.createTempDirectory(context.getCacheDir().toPath(), "download-test").toFile();
        Global.DOWNLOADFOLDER = root;
    }

    @After
    public void tearDown() {
        database.close();
        Global.client = null;
        Global.recursiveDelete(root);
        Global.DOWNLOADFOLDER = null;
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
        assertTrue(downloader.persistNow());
        long before = System.currentTimeMillis();
        downloader.runDownload();
        assertEquals(1, calls.get());
        assertEquals(GalleryDownloaderV2.Status.FAILED, downloader.getStatus());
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
        assertEquals(GalleryDownloaderV2.Status.FAILED, restored.getStatus());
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
        assertEquals(GalleryDownloaderV2.Status.FAILED, downloader.getStatus());
        org.robolectric.util.ReflectionHelpers.setField(downloader, "retryAt", System.currentTimeMillis() - 1);
        downloader.retry();
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
    }

    @Test
    public void pausingRetryWaitDoesNotEraseDeadline() throws Exception {
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, "Test", null, 123);
        downloader.setStatus(GalleryDownloaderV2.Status.DOWNLOADING);
        org.robolectric.util.ReflectionHelpers.setField(downloader, "failure", DownloadFailure.RATE_LIMIT);
        long deadline = System.currentTimeMillis() + 10000;
        org.robolectric.util.ReflectionHelpers.setField(downloader, "retryAt", deadline);
        CountDownLatch started = new CountDownLatch(1);
        Thread waiter = new Thread(() -> {
            started.countDown();
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(downloader, "awaitRetry");
        });
        waiter.start();
        assertTrue(started.await(5, TimeUnit.SECONDS));
        downloader.setStatus(GalleryDownloaderV2.Status.PAUSED);
        waiter.join(5000);
        assertFalse(waiter.isAlive());
        assertEquals(deadline, downloader.snapshot().getAsLong("retry_at").longValue());
        downloader.retry();
        assertEquals(GalleryDownloaderV2.Status.PAUSED, downloader.getStatus());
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
        assertTrue(DownloadTaskStore.saveNow(DownloadTaskStore.generation(), saved));
        GalleryDownloaderV2 downloader = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 123)
            .findFirst().orElseThrow(AssertionError::new).downloader();

        downloader.runDownload();

        assertEquals(0, calls.get());
        assertEquals(GalleryDownloaderV2.Status.FAILED, downloader.getStatus());
        assertEquals(DownloadFailure.RATE_LIMIT, downloader.getFailure());
        CountDownLatch stored = new CountDownLatch(1);
        DownloadTaskStore.execute(stored::countDown);
        assertTrue(stored.await(5, TimeUnit.SECONDS));
        GalleryDownloaderV2 persisted = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 123)
            .findFirst().orElseThrow(AssertionError::new).downloader();
        assertEquals(GalleryDownloaderV2.Status.FAILED, persisted.getStatus());
        assertEquals(DownloadFailure.RATE_LIMIT, persisted.getFailure());
        assertEquals(deadline, persisted.snapshot().getAsLong("retry_at").longValue());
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
}
