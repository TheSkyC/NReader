// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import com.google.android.material.button.MaterialButton;
import com.theskyc.nreader.R;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.async.downloader.DownloadQueue;
import com.theskyc.nreader.async.downloader.GalleryDownloaderManager;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackHostLifecycleTest.TestFeedbackActivity;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class DownloadStopFeedbackTest {
    @Rule public final com.theskyc.nreader.WorkManagerTestScope workManagerScope =
        new com.theskyc.nreader.WorkManagerTestScope();
    private ActivityController<TestFeedbackActivity> controller;
    private TestFeedbackActivity activity;
    private DatabaseHelper database;
    private File root;
    private ExecutorService cleanup;

    @Before
    public void setUp() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        database = new DatabaseHelper(application);
        database.getWritableDatabase();
        Global.initFromShared(application);
        root = Files.createTempDirectory(application.getCacheDir().toPath(), "stop-feedback").toFile();
        Global.DOWNLOADFOLDER = root;
        cleanup = ReflectionHelpers.getStaticField(GalleryDownloaderV2.class, "cleanupExecutor");
        controller = Robolectric.buildActivity(TestFeedbackActivity.class).setup();
        activity = controller.get();
    }

    @After
    public void tearDown() throws Exception {
        FeedbackCenter.onProcessBackground();
        shadowOf(Looper.getMainLooper()).idle();
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        controller.pause().stop().destroy();
        database.close();
        Global.recursiveDelete(root);
        Global.DOWNLOADFOLDER = null;
    }

    @Test
    public void backgroundRejectionStillCleansStoppedFiles() throws Exception {
        GalleryDownloaderManager manager = managerWithPage(135);
        File page = new File(manager.downloader().getFolder(), "001.png");
        FeedbackCenter.onProcessBackground();

        GalleryCardActions.stopDownload(activity, manager.downloader());
        shadowOf(Looper.getMainLooper()).idle();
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);

        assertFalse(page.exists());
    }

    @Test
    public void navigatingAwayCompletesStoppedDownloadCleanup() throws Exception {
        GalleryDownloaderManager manager = managerWithPage(136);
        File page = new File(manager.downloader().getFolder(), "001.png");
        GalleryCardActions.stopDownload(activity, manager.downloader());
        View content = activity.findViewById(android.R.id.content);
        assertNotNull(com.theskyc.nreader.FeedbackTestSupport.findText(
            content, activity.getString(R.string.download_stopped)));
        assertNotNull(findAction(content));

        FeedbackCenter.detach(activity);
        shadowOf(Looper.getMainLooper()).idle();
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);

        assertFalse(page.exists());
    }

    @Test
    public void undoActionKeepsFilesAndRequeuesDownload() throws Exception {
        ExecutorService workExecutor = java.util.concurrent.Executors.newFixedThreadPool(2);
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(activity,
            new androidx.work.Configuration.Builder().setExecutor(workExecutor).build(),
            androidx.work.testing.WorkManagerTestInitHelper.ExecutorsMode.PRESERVE_EXECUTORS);
        java.util.concurrent.locks.ReentrantLock workerLock = ReflectionHelpers.getStaticField(
            com.theskyc.nreader.async.downloader.DownloadGalleryV2.class, "lock");
        workerLock.lock();
        try {
            GalleryDownloaderManager manager = managerWithPage(137);
            File page = new File(manager.downloader().getFolder(), "001.png");
            GalleryCardActions.stopDownload(activity, manager.downloader());
            MaterialButton action = findAction(activity.findViewById(android.R.id.content));
            assertNotNull(action);

            action.performClick();
            action.performClick();
            shadowOf(Looper.getMainLooper()).idle();
            cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
            cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
            CountDownLatch stored = new CountDownLatch(1);
            DownloadTaskStore.execute(stored::countDown);
            assertTrue(stored.await(5, TimeUnit.SECONDS));
            assertTrue(page.exists());
            GalleryDownloaderV2 replacement = DownloadQueue.getDownloaders().stream()
                .filter(task -> task.getId() == 137).findFirst().orElse(null);
            assertNotNull(replacement);
            DownloadQueue.remove(replacement, false);
        } finally {
            workerLock.unlock();
            workExecutor.shutdownNow();
        }
    }

    private GalleryDownloaderManager managerWithPage(int id) throws Exception {
        GalleryDownloaderManager manager = new GalleryDownloaderManager(activity, "Stopped", null, id);
        assertTrue(DownloadQueue.add(manager));
        File folder = new File(root, "[" + id + "] Stopped");
        assertTrue(folder.mkdirs());
        Files.write(new File(folder, "001.png").toPath(), new byte[]{1});
        ReflectionHelpers.setField(manager.downloader(), "folder", folder);
        return manager;
    }

    private static MaterialButton findAction(View view) {
        if (view instanceof MaterialButton) return (MaterialButton) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                MaterialButton result = findAction(group.getChildAt(index));
                if (result != null) return result;
            }
        }
        return null;
    }
}
