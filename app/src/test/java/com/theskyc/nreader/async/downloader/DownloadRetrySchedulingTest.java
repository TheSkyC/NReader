// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.app.Application;
import android.content.Context;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.work.ListenableWorker;
import androidx.work.Configuration;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkerFactory;
import androidx.work.WorkerParameters;
import androidx.work.testing.TestWorkerBuilder;
import androidx.work.testing.TestDriver;
import androidx.work.testing.WorkManagerTestInitHelper;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.WorkManagerTestScope;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class DownloadRetrySchedulingTest {
    @Rule public final WorkManagerTestScope workManagerScope = new WorkManagerTestScope();
    private Context context;
    private DatabaseHelper database;
    private ExecutorService workExecutor;
    private static CountDownLatch blockingWorkerStarted;
    private static CountDownLatch releaseBlockingWorker;

    @Before
    public void setUp() throws IOException {
        context = RuntimeEnvironment.getApplication();
        android.provider.Settings.Global.putInt(context.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, 1);
        context.deleteDatabase("Entries.db");
        database = new DatabaseHelper(context);
        database.getWritableDatabase();
        Global.initFromShared(context);
        DownloadTaskStore.restore(null, () -> { });
        workExecutor = Executors.newFixedThreadPool(4);
        WorkerFactory workerFactory = new WorkerFactory() {
            @Override public ListenableWorker createWorker(Context appContext, String workerClassName,
                                                            WorkerParameters parameters) {
                return workerClassName.equals(BlockingRecoveryWorker.class.getName())
                    ? new BlockingRecoveryWorker(appContext, parameters) : null;
            }
        };
        WorkManagerTestInitHelper.initializeTestWorkManager(context,
            new Configuration.Builder().setExecutor(workExecutor).setWorkerFactory(workerFactory).build(),
            WorkManagerTestInitHelper.ExecutorsMode.PRESERVE_EXECUTORS);
    }

    @After
    public void tearDown() throws IOException {
        workExecutor.shutdownNow();
        blockingWorkerStarted = null;
        releaseBlockingWorker = null;
        DownloadTaskStore.restore(null, () -> { });
        Global.client = null;
        database.close();
    }

    @Test
    public void queuedTaskHasRecoveryWakeBeforeNormalWorkerCanRun() throws Exception {
        ReentrantLock workerLock = org.robolectric.util.ReflectionHelpers.getStaticField(DownloadGalleryV2.class, "lock");
        workerLock.lock();
        try {
            DownloadGalleryV2.enqueue(context, new GalleryDownloaderManager(context, "Protected", null, 820));
            CountDownLatch stored = new CountDownLatch(1);
            DownloadTaskStore.execute(stored::countDown);
            assertTrue(stored.await(10, TimeUnit.SECONDS));
            assertTrue(DownloadTaskStore.load(context).stream().anyMatch(item -> item.downloader().getId() == 820));
            List<WorkInfo> recovery = WorkManager.getInstance(context).getWorkInfosByTag("download-queue-recovery")
                .get(5, TimeUnit.SECONDS);
            assertTrue(recovery.stream().anyMatch(item -> item.getState() == WorkInfo.State.ENQUEUED));
        } finally {
            workerLock.unlock();
        }
    }

    @Test
    public void repeatedQueueHandoffsKeepOneRecoveryWake() throws Exception {
        ReentrantLock workerLock = org.robolectric.util.ReflectionHelpers.getStaticField(DownloadGalleryV2.class, "lock");
        workerLock.lock();
        try {
            DownloadGalleryV2.enqueue(context, new GalleryDownloaderManager(context, "First", null, 830));
            CountDownLatch firstStored = new CountDownLatch(1);
            DownloadTaskStore.execute(firstStored::countDown);
            assertTrue(firstStored.await(10, TimeUnit.SECONDS));
            WorkInfo first = WorkManager.getInstance(context).getWorkInfosByTag("download-queue-recovery")
                .get(5, TimeUnit.SECONDS).stream()
                .filter(item -> item.getState() == WorkInfo.State.ENQUEUED)
                .findFirst().orElseThrow(AssertionError::new);
            DownloadGalleryV2.enqueue(context, new GalleryDownloaderManager(context, "Second", null, 831));
            CountDownLatch stored = new CountDownLatch(1);
            DownloadTaskStore.execute(stored::countDown);
            assertTrue(stored.await(10, TimeUnit.SECONDS));
            List<WorkInfo> recovery = WorkManager.getInstance(context).getWorkInfosByTag("download-queue-recovery")
                .get(5, TimeUnit.SECONDS);
            assertEquals(1, recovery.stream().filter(item -> item.getState() == WorkInfo.State.ENQUEUED).count());
            assertEquals(first.getId(), recovery.stream().filter(item -> item.getState() == WorkInfo.State.ENQUEUED)
                .findFirst().orElseThrow(AssertionError::new).getId());
        } finally {
            workerLock.unlock();
        }
    }

    @Test
    public void runningRecoveryChainReusesAndCancelsBlockedSuccessorAfterReconciliation() throws Exception {
        blockingWorkerStarted = new CountDownLatch(1);
        releaseBlockingWorker = new CountDownLatch(1);
        WorkManager manager = WorkManager.getInstance(context);
        OneTimeWorkRequest blocker = new OneTimeWorkRequest.Builder(BlockingRecoveryWorker.class).build();
        manager.enqueueUniqueWork("download-queue-recovery", androidx.work.ExistingWorkPolicy.KEEP, blocker)
            .getResult().get(5, TimeUnit.SECONDS);
        TestDriver driver = WorkManagerTestInitHelper.getTestDriver(context);
        assertNotNull(driver);
        driver.setInitialDelayMet(blocker.getId());
        long startDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (blockingWorkerStarted.getCount() != 0 && System.nanoTime() < startDeadline) {
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertEquals("recovery worker did not start", 0L, blockingWorkerStarted.getCount());

        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), worker.doWork());

        List<WorkInfo> chain = manager.getWorkInfosForUniqueWork("download-queue-recovery")
            .get(5, TimeUnit.SECONDS);
        WorkInfo successor = chain.stream().filter(info -> !info.getId().equals(blocker.getId()))
            .findFirst().orElseThrow(AssertionError::new);
        assertEquals(WorkInfo.State.CANCELLED,
            manager.getWorkInfoById(successor.getId()).get(5, TimeUnit.SECONDS).getState());

        releaseBlockingWorker.countDown();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        WorkInfo parent;
        do {
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
            parent = manager.getWorkInfoById(blocker.getId()).get(5, TimeUnit.SECONDS);
            if (parent.getState() == WorkInfo.State.RUNNING) Thread.sleep(10);
        } while (parent.getState() == WorkInfo.State.RUNNING && System.nanoTime() < deadline);
        assertEquals(WorkInfo.State.SUCCEEDED, parent.getState());
        assertEquals(0, manager.getWorkInfosByTag("download-queue-recovery").get(5, TimeUnit.SECONDS)
            .stream().filter(info -> info.getState() == WorkInfo.State.ENQUEUED
                || info.getState() == WorkInfo.State.BLOCKED || info.getState() == WorkInfo.State.RUNNING).count());
    }

    public static final class BlockingRecoveryWorker extends androidx.work.Worker {
        public BlockingRecoveryWorker(Context context, WorkerParameters parameters) {
            super(context, parameters);
        }

        @NonNull @Override public Result doWork() {
            CountDownLatch started = blockingWorkerStarted;
            CountDownLatch release = releaseBlockingWorker;
            if (started == null || release == null) return Result.failure();
            started.countDown();
            try {
                return release.await(10, TimeUnit.SECONDS) ? Result.success() : Result.failure();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return Result.retry();
            }
        }
    }

    @Test
    public void unexpectedWorkerFailureLeavesRecoveryWakeEnqueued() throws Exception {
        AtomicReference<java.util.UUID> recoveryId = new AtomicReference<>();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            try {
                List<WorkInfo> work = WorkManager.getInstance(context)
                    .getWorkInfosByTag("download-queue-recovery").get(5, TimeUnit.SECONDS);
                recoveryId.set(work.stream().filter(item -> item.getState() == WorkInfo.State.ENQUEUED)
                    .findFirst().orElseThrow(AssertionError::new).getId());
            } catch (Exception exception) {
                throw new IOException("Unable to inspect queue recovery", exception);
            }
            throw new AssertionError("Injected worker failure");
        }).build();
        assertTrue(DownloadQueue.add(new GalleryDownloaderManager(context, "Test", null, 816)));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertThrows(AssertionError.class, worker::doWork);
        assertNotNull(recoveryId.get());
        WorkInfo recovery = WorkManager.getInstance(context).getWorkInfoById(recoveryId.get()).get(5, TimeUnit.SECONDS);
        assertEquals(WorkInfo.State.ENQUEUED, recovery.getState());
    }

    @Test
    public void recoveryWakeReconcilesWaitPersistedBeforeWorkerFailure() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "600")
                .body(ResponseBody.create(null, "{}")).build();
        }).build();
        GalleryDownloaderManager task = new GalleryDownloaderManager(context, "Interrupted wait", null, 819);
        task.downloader().addObserver(new DownloadObserver() {
            @Override public void triggerStartDownload(GalleryDownloaderV2 downloader) { }
            @Override public void triggerUpdateProgress(GalleryDownloaderV2 downloader, int reach, int total) { }
            @Override public void triggerEndDownload(GalleryDownloaderV2 downloader) { }
            @Override public void triggerCancelDownload(GalleryDownloaderV2 downloader) { }
            @Override public void triggerPauseDownload(GalleryDownloaderV2 downloader) {
                throw new AssertionError("Injected failure after retry persistence");
            }
        });
        assertTrue(DownloadQueue.add(task));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertThrows(AssertionError.class, worker::doWork);
        assertEquals(1, requests.get());
        assertTrue(DownloadTaskStore.load(context).stream()
            .anyMatch(item -> item.downloader().getId() == 819 && item.downloader().isWaitingForRetry()));
        assertTrue(WorkManager.getInstance(context).getWorkInfosForUniqueWork("download-retry-819")
            .get(5, TimeUnit.SECONDS).isEmpty());
        WorkInfo recovery = WorkManager.getInstance(context).getWorkInfosByTag("download-queue-recovery")
            .get(5, TimeUnit.SECONDS).stream().filter(item -> item.getState() == WorkInfo.State.ENQUEUED)
            .findFirst().orElseThrow(AssertionError::new);

        DownloadTaskStore.restore(null, () -> { });
        TestDriver driver = WorkManagerTestInitHelper.getTestDriver(context);
        assertNotNull(driver);
        driver.setInitialDelayMet(recovery.getId());
        awaitRetryQueue();

        assertEquals(1, requests.get());
        assertTrue(DownloadQueue.getDownloaders().stream()
            .anyMatch(item -> item.getId() == 819 && item.isWaitingForRetry()));
        assertEquals(WorkInfo.State.ENQUEUED, WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("download-retry-819").get(5, TimeUnit.SECONDS).get(0).getState());
    }

    @Test
    public void recoveryWakeExistsBeforeRequestAndIsCanceledAfterReconciliation() throws Exception {
        AtomicReference<WorkInfo> recovery = new AtomicReference<>();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            try {
                List<WorkInfo> work = WorkManager.getInstance(context)
                    .getWorkInfosByTag("download-queue-recovery").get(5, TimeUnit.SECONDS);
                recovery.set(work.stream().filter(item -> item.getState() == WorkInfo.State.ENQUEUED)
                    .findFirst().orElse(null));
            } catch (Exception exception) {
                throw new IOException("Unable to inspect queue recovery", exception);
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(404).message("Not found").body(ResponseBody.create(null, "{}")).build();
        }).build();
        GalleryDownloaderManager task = new GalleryDownloaderManager(context, "Test", null, 815);
        assertTrue(DownloadQueue.add(task));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        assertNotNull(recovery.get());
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        WorkInfo result;
        do {
            result = WorkManager.getInstance(context).getWorkInfoById(recovery.get().getId()).get(5, TimeUnit.SECONDS);
        } while (result.getState() != WorkInfo.State.CANCELLED && System.nanoTime() < deadline);
        assertEquals(WorkInfo.State.CANCELLED, result.getState());
    }

    @Test
    public void waitingTaskReleasesQueueAndSchedulesDelayedWake() throws Exception {
        AtomicInteger firstRequests = new AtomicInteger();
        AtomicInteger secondRequests = new AtomicInteger();
        AtomicReference<java.util.UUID> scheduledBeforeNextTask = new AtomicReference<>();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            boolean first = chain.request().url().encodedPath().endsWith("/801");
            int firstAttempt = first ? firstRequests.incrementAndGet() : 0;
            if (!first) {
                secondRequests.incrementAndGet();
                try {
                    List<WorkInfo> work = WorkManager.getInstance(context)
                        .getWorkInfosForUniqueWork("download-retry-801").get(5, TimeUnit.SECONDS);
                    if (work.size() == 1) scheduledBeforeNextTask.set(work.get(0).getId());
                } catch (Exception exception) {
                    throw new IOException("Unable to inspect scheduled retry", exception);
                }
            }
            Response.Builder response = new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .body(ResponseBody.create(null, "{}"));
            return first && firstAttempt == 1 ? response.code(429).message("Rate limited").header("Retry-After", "60").build()
                : response.code(404).message("Not found").build();
        }).build();
        GalleryDownloaderManager waiting = new GalleryDownloaderManager(context, "Waiting", null, 801);
        GalleryDownloaderManager next = new GalleryDownloaderManager(context, "Next", null, 802);
        assertTrue(DownloadQueue.add(waiting));
        assertTrue(DownloadQueue.add(next));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        assertEquals(1, firstRequests.get());
        assertEquals(1, secondRequests.get());
        assertTrue(waiting.downloader().isWaitingForRetry());
        assertEquals(GalleryDownloaderV2.Status.FAILED, next.downloader().getStatus());
        org.robolectric.util.ReflectionHelpers.setField(worker, "currentDownload", waiting.downloader());
        worker.onStopped();
        assertTrue(waiting.downloader().isWaitingForRetry());
        org.robolectric.util.ReflectionHelpers.setField(worker, "currentDownload", null);
        List<WorkInfo> scheduled = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("download-retry-801").get(5, TimeUnit.SECONDS);
        assertEquals(1, scheduled.size());
        assertEquals(WorkInfo.State.ENQUEUED, scheduled.get(0).getState());
        assertNotNull(scheduledBeforeNextTask.get());
        assertEquals(scheduledBeforeNextTask.get(), scheduled.get(0).getId());
        assertEquals(1, DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 801 && task.downloader().isWaitingForRetry()).count());
        org.robolectric.util.ReflectionHelpers.setField(waiting.downloader(), "retryAt", 0L);
        org.robolectric.util.ReflectionHelpers.setField(waiting.downloader(), "retryElapsedUntil", 0L);
        TestDriver driver = WorkManagerTestInitHelper.getTestDriver(context);
        assertNotNull(driver);
        driver.setInitialDelayMet(scheduled.get(0).getId());
        awaitRetryQueue();
        assertEquals(2, firstRequests.get());
        assertEquals(GalleryDownloaderV2.Status.FAILED, waiting.downloader().getStatus());
    }

    @Test
    public void rateLimitedPagePersistsItsAttemptAndReleasesQueue() throws Exception {
        java.io.File previousFolder = Global.DOWNLOADFOLDER;
        Global.DOWNLOADFOLDER = new java.io.File(context.getCacheDir(), "retry-page-test");
        AtomicInteger pageRequests = new AtomicInteger();
        AtomicInteger nextRequests = new AtomicInteger();
        try {
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                boolean page = chain.request().url().encodedPath().endsWith("/1.png");
                if (page) pageRequests.incrementAndGet();
                else nextRequests.incrementAndGet();
                Response.Builder response = new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .body(ResponseBody.create(null, "{}"));
                return page ? response.code(429).message("Rate limited").header("Retry-After", "60").build()
                    : response.code(404).message("Not found").build();
            }).build();
            Gallery gallery = new Gallery(context, "{\"id\":817,\"num_pages\":1,\"title\":{\"pretty\":\"Page retry\"},"
                + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
            GalleryDownloaderManager waiting = new GalleryDownloaderManager(context, gallery, 0, 0);
            GalleryDownloaderManager next = new GalleryDownloaderManager(context, "Next page task", null, 818);
            assertTrue(DownloadQueue.add(waiting));
            assertTrue(DownloadQueue.add(next));

            DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
            assertEquals(ListenableWorker.Result.success(), worker.doWork());

            assertEquals(1, pageRequests.get());
            assertEquals(1, nextRequests.get());
            assertTrue(waiting.downloader().isWaitingForRetry());
            GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
                .filter(task -> task.downloader().getId() == 817).findFirst().orElseThrow(AssertionError::new).downloader();
            assertTrue(restored.isWaitingForRetry());
            assertEquals(1, restored.snapshot().getAsInteger("page_number").intValue());
            assertEquals(1, restored.snapshot().getAsInteger("page_attempts").intValue());
            assertEquals(WorkInfo.State.ENQUEUED, WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork("download-retry-817").get(5, TimeUnit.SECONDS).get(0).getState());
        } finally {
            Global.DOWNLOADFOLDER = previousFolder;
        }
    }

    @Test
    public void pageRateLimitArrivingDuringPauseStillDelaysResume() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            throw new IOException("Unexpected request before deadline");
        }).build();
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, "Paused page", null, 820);
        assertTrue(DownloadQueue.add(manager));
        GalleryDownloaderV2 task = manager.downloader();
        task.setStatus(GalleryDownloaderV2.Status.PAUSED);
        org.robolectric.util.ReflectionHelpers.setField(task, "failure", DownloadFailure.RATE_LIMIT);
        org.robolectric.util.ReflectionHelpers.setField(task, "retryAfter", "60");
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(task, "retryAfterFailure",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class, 1));

        assertEquals(GalleryDownloaderV2.Status.PAUSED, task.getStatus());
        GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
            .filter(item -> item.downloader().getId() == 820).findFirst().orElseThrow(AssertionError::new).downloader();
        assertEquals(GalleryDownloaderV2.Status.PAUSED, restored.getStatus());
        assertTrue(restored.retryWaitMillis() > 0);
        task.retry();
        assertTrue(task.isWaitingForRetry());
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        assertEquals(0, requests.get());
    }

    @Test
    public void metadataRateLimitHeaderSurvivesPauseDuringBodyRead() throws Exception {
        assertMetadataRateLimitSurvivesInterruption(false);
    }

    @Test
    public void metadataRateLimitHeaderSurvivesSystemStopDuringBodyRead() throws Exception {
        assertMetadataRateLimitSurvivesInterruption(true);
    }

    private void assertMetadataRateLimitSurvivesInterruption(boolean systemStop) throws Exception {
        AtomicReference<GalleryDownloaderV2> taskRef = new AtomicReference<>();
        AtomicReference<DownloadGalleryV2> workerRef = new AtomicReference<>();
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            okio.Source interrupted = new okio.Source() {
                @Override public long read(okio.Buffer sink, long count) throws IOException {
                    if (systemStop) workerRef.get().stop(WorkInfo.STOP_REASON_PREEMPT);
                    else taskRef.get().setStatus(GalleryDownloaderV2.Status.PAUSED);
                    throw new IOException("Response body interrupted after headers");
                }
                @Override public okio.Timeout timeout() { return okio.Timeout.NONE; }
                @Override public void close() { }
            };
            ResponseBody body = new ResponseBody() {
                private final okio.BufferedSource source = okio.Okio.buffer(interrupted);
                @Override public okhttp3.MediaType contentType() { return null; }
                @Override public long contentLength() { return -1; }
                @Override public okio.BufferedSource source() { return source; }
            };
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "60").body(body).build();
        }).build();
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, "Interrupted metadata", null, 821);
        taskRef.set(manager.downloader());
        assertTrue(DownloadQueue.add(manager));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        workerRef.set(worker);
        assertEquals(ListenableWorker.Result.success(), worker.doWork());

        assertEquals(1, requests.get());
        assertEquals(systemStop ? GalleryDownloaderV2.Status.NOT_STARTED : GalleryDownloaderV2.Status.PAUSED,
            manager.downloader().getStatus());
        GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
            .filter(item -> item.downloader().getId() == 821).findFirst().orElseThrow(AssertionError::new).downloader();
        assertTrue(restored.retryWaitMillis() >= TimeUnit.SECONDS.toMillis(55));
        if (!systemStop) manager.downloader().retry();
        assertTrue(manager.downloader().isWaitingForRetry());
        DownloadGalleryV2 resumed = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), resumed.doWork());
        assertEquals(1, requests.get());
    }

    @Test
    public void unrepresentableRetryFailsWithoutSchedulingOrSendingAgain() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "99999999999999999999999")
                .body(ResponseBody.create(null, "{}")).build();
        }).build();
        GalleryDownloaderManager task = new GalleryDownloaderManager(context, "Overflow", null, 810);
        assertTrue(DownloadQueue.add(task));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        assertEquals(GalleryDownloaderV2.Status.FAILED, task.downloader().getStatus());
        assertTrue(task.downloader().hasUnrepresentableRetry());
        assertTrue(WorkManager.getInstance(context).getWorkInfosForUniqueWork("download-retry-810")
            .get(5, TimeUnit.SECONDS).isEmpty());

        GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
            .filter(entry -> entry.downloader().getId() == 810).findFirst().get().downloader();
        assertEquals(GalleryDownloaderV2.Status.FAILED, restored.getStatus());
        assertTrue(restored.hasUnrepresentableRetry());
        task.downloader().retry();
        restored.retry();
        assertEquals(GalleryDownloaderV2.Status.FAILED, task.downloader().getStatus());
        assertEquals(GalleryDownloaderV2.Status.FAILED, restored.getStatus());
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        assertEquals(1, requests.get());
    }

    @Test
    public void retryBeyondAutomaticWaitLimitRequiresManualRetryAndPreservesDeadline() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "86401")
                .body(ResponseBody.create(null, "{}")).build();
        }).build();
        GalleryDownloaderManager task = new GalleryDownloaderManager(context, "Long rate limit", null, 824);
        assertTrue(DownloadQueue.add(task));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();

        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        GalleryDownloaderV2 downloader = task.downloader();
        assertEquals(1, requests.get());
        assertEquals(GalleryDownloaderV2.Status.FAILED, downloader.getStatus());
        assertEquals(DownloadFailure.RATE_LIMIT, downloader.getFailure());
        assertTrue(downloader.retryWaitMillis() > DownloadRetryPolicy.MAX_AUTOMATIC_WAIT_MILLIS);
        assertTrue(WorkManager.getInstance(context).getWorkInfosForUniqueWork("download-retry-824")
            .get(5, TimeUnit.SECONDS).isEmpty());

        long deadline = downloader.snapshot().getAsLong("retry_at");
        downloader.retry();
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, downloader.getStatus());
        assertEquals(deadline, downloader.snapshot().getAsLong("retry_at").longValue());
        assertTrue(downloader.isWaitingForRetry());
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        assertEquals(1, requests.get());
        assertEquals(GalleryDownloaderV2.Status.FAILED, downloader.getStatus());
    }

    @Test
    public void undoStopPreservesRateLimitArrivingDuringCancellation() throws Exception {
        assertUndoPreservesRateLimit("60", false);
    }

    @Test
    public void undoStopPreservesUnrepresentableRateLimitDuringCancellation() throws Exception {
        assertUndoPreservesRateLimit("99999999999999999999999", true);
    }

    @Test
    public void undoStopPreservesPageRateLimitDuringResponseClose() throws Exception {
        java.io.File previousFolder = Global.DOWNLOADFOLDER;
        Global.DOWNLOADFOLDER = new java.io.File(context.getCacheDir(), "undo-page-retry-test");
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<GalleryDownloaderV2> taskRef = new AtomicReference<>();
        try {
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                requests.incrementAndGet();
                okio.Source closing = new okio.Source() {
                    @Override public long read(okio.Buffer sink, long count) { return -1; }
                    @Override public okio.Timeout timeout() { return okio.Timeout.NONE; }
                    @Override public void close() {
                        StoppedDownload stopped = DownloadQueue.stopForUndo(taskRef.get());
                        if (stopped == null) throw new AssertionError("Unable to stop task");
                        stopped.undo(null);
                    }
                };
                ResponseBody body = new ResponseBody() {
                    private final okio.BufferedSource source = okio.Okio.buffer(closing);
                    @Override public okhttp3.MediaType contentType() { return null; }
                    @Override public long contentLength() { return -1; }
                    @Override public okio.BufferedSource source() { return source; }
                };
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(429).message("Rate limited").header("Retry-After", "60").body(body).build();
            }).build();
            Gallery gallery = new Gallery(context, "{\"id\":823,\"num_pages\":1,\"title\":{\"pretty\":\"Stopped page\"},"
                + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
            GalleryDownloaderManager manager = new GalleryDownloaderManager(context, gallery, 0, 0);
            taskRef.set(manager.downloader());
            assertTrue(DownloadQueue.add(manager));
            DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
            assertEquals(ListenableWorker.Result.success(), worker.doWork());
            ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
                GalleryDownloaderV2.class, "cleanupExecutor");
            cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
            cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
            CountDownLatch stored = new CountDownLatch(1);
            DownloadTaskStore.execute(stored::countDown);
            assertTrue(stored.await(10, TimeUnit.SECONDS));
            GalleryDownloaderV2 restored = DownloadQueue.getDownloaders().stream()
                .filter(task -> task.getId() == 823).findFirst().orElseThrow(AssertionError::new);
            assertEquals(1, requests.get());
            assertTrue(restored.isWaitingForRetry());
            assertTrue(restored.retryWaitMillis() >= TimeUnit.SECONDS.toMillis(55));
            assertEquals(1, restored.snapshot().getAsInteger("page_attempts").intValue());
        } finally {
            Global.DOWNLOADFOLDER = previousFolder;
        }
    }

    private void assertUndoPreservesRateLimit(String hint, boolean unrepresentable) throws Exception {
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<GalleryDownloaderV2> taskRef = new AtomicReference<>();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            okio.Source interrupted = new okio.Source() {
                @Override public long read(okio.Buffer sink, long count) throws IOException {
                    StoppedDownload stopped = DownloadQueue.stopForUndo(taskRef.get());
                    if (stopped == null) throw new AssertionError("Unable to stop task");
                    stopped.undo(null);
                    throw new IOException("Response body interrupted after headers");
                }
                @Override public okio.Timeout timeout() { return okio.Timeout.NONE; }
                @Override public void close() { }
            };
            ResponseBody body = new ResponseBody() {
                private final okio.BufferedSource source = okio.Okio.buffer(interrupted);
                @Override public okhttp3.MediaType contentType() { return null; }
                @Override public long contentLength() { return -1; }
                @Override public okio.BufferedSource source() { return source; }
            };
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", hint).body(body).build();
        }).build();
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, "Stopped metadata", null, 822);
        taskRef.set(manager.downloader());
        assertTrue(DownloadQueue.add(manager));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        java.util.concurrent.ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
            GalleryDownloaderV2.class, "cleanupExecutor");
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        CountDownLatch stored = new CountDownLatch(1);
        DownloadTaskStore.execute(stored::countDown);
        assertTrue(stored.await(10, TimeUnit.SECONDS));
        GalleryDownloaderV2 restored = DownloadQueue.getDownloaders().stream()
            .filter(task -> task.getId() == 822).findFirst().orElseThrow(AssertionError::new);
        assertEquals(1, requests.get());
        if (unrepresentable) {
            assertTrue(restored.hasUnrepresentableRetry());
            assertEquals(GalleryDownloaderV2.Status.FAILED, restored.getStatus());
        } else {
            assertTrue(restored.isWaitingForRetry());
            assertTrue(restored.retryWaitMillis() >= TimeUnit.SECONDS.toMillis(55));
        }
    }

    @Test
    public void undoStopPreservesRetryDeadlineAndUnrepresentableFailure() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            String hint = chain.request().url().encodedPath().endsWith("/811")
                ? "600" : "99999999999999999999999";
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", hint)
                .body(ResponseBody.create(null, "{}")).build();
        }).build();
        GalleryDownloaderManager waiting = new GalleryDownloaderManager(context, "Wait", null, 811);
        GalleryDownloaderManager overflow = new GalleryDownloaderManager(context, "Overflow", null, 812);
        assertTrue(DownloadQueue.add(waiting));
        assertTrue(DownloadQueue.add(overflow));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        long deadline = waiting.downloader().snapshot().getAsLong("retry_at");
        long elapsedDeadline = waiting.downloader().snapshot().getAsLong("retry_elapsed_deadline");
        assertEquals(2, requests.get());
        StoppedDownload waitingStop = DownloadQueue.stopForUndo(waiting.downloader());
        StoppedDownload overflowStop = DownloadQueue.stopForUndo(overflow.downloader());
        assertNotNull(waitingStop);
        assertNotNull(overflowStop);
        waitingStop.undo(null);
        overflowStop.undo(null);
        java.util.concurrent.ExecutorService cleanup = org.robolectric.util.ReflectionHelpers.getStaticField(
            GalleryDownloaderV2.class, "cleanupExecutor");
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        cleanup.submit(() -> { }).get(5, TimeUnit.SECONDS);
        CountDownLatch stored = new CountDownLatch(1);
        DownloadTaskStore.execute(stored::countDown);
        assertTrue(stored.await(10, TimeUnit.SECONDS));
        GalleryDownloaderV2 restoredWait = DownloadQueue.getDownloaders().stream()
            .filter(task -> task.getId() == 811).findFirst().get();
        GalleryDownloaderV2 restoredOverflow = DownloadQueue.getDownloaders().stream()
            .filter(task -> task.getId() == 812).findFirst().get();
        assertEquals(deadline, restoredWait.snapshot().getAsLong("retry_at").longValue());
        assertEquals(1, restoredWait.snapshot().getAsInteger("metadata_attempts").intValue());
        assertTrue(restoredWait.isWaitingForRetry());
        assertEquals(GalleryDownloaderV2.Status.FAILED, restoredOverflow.getStatus());
        assertTrue(restoredOverflow.hasUnrepresentableRetry());
        GalleryDownloaderV2 persistedWait = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 811).findFirst().get().downloader();
        GalleryDownloaderV2 persistedOverflow = DownloadTaskStore.load(context).stream()
            .filter(task -> task.downloader().getId() == 812).findFirst().get().downloader();
        assertEquals(elapsedDeadline, persistedWait.snapshot().getAsLong("retry_elapsed_deadline").longValue());
        assertTrue(persistedWait.isWaitingForRetry());
        assertEquals(1, persistedWait.snapshot().getAsInteger("metadata_attempts").intValue());
        assertTrue(persistedOverflow.hasUnrepresentableRetry());
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        assertEquals(2, requests.get());
    }

    @Test
    public void staleWakeDoesNotResumePausedTask() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "60")
                .body(ResponseBody.create(null, "{}")).build();
        }).build();
        GalleryDownloaderManager task = new GalleryDownloaderManager(context, "Paused", null, 803);
        assertTrue(DownloadQueue.add(task));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        List<WorkInfo> scheduled = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("download-retry-803").get(5, TimeUnit.SECONDS);
        assertEquals(1, scheduled.size());
        task.downloader().setStatus(GalleryDownloaderV2.Status.PAUSED);
        TestDriver driver = WorkManagerTestInitHelper.getTestDriver(context);
        assertNotNull(driver);
        driver.setInitialDelayMet(scheduled.get(0).getId());
        awaitRetryQueue();
        assertEquals(1, requests.get());
        assertEquals(GalleryDownloaderV2.Status.PAUSED, task.downloader().getStatus());
    }

    @Test
    public void staleWakeDoesNotRestartCanceledTask() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "60")
                .body(ResponseBody.create(null, "{}")).build();
        }).build();
        GalleryDownloaderManager task = new GalleryDownloaderManager(context, "Canceled", null, 808);
        assertTrue(DownloadQueue.add(task));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        List<WorkInfo> scheduled = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("download-retry-808").get(5, TimeUnit.SECONDS);
        assertEquals(1, scheduled.size());
        CountDownLatch canceled = new CountDownLatch(1);
        task.downloader().cancel(false, canceled::countDown);
        assertTrue(canceled.await(5, TimeUnit.SECONDS));
        CountDownLatch stored = new CountDownLatch(1);
        DownloadTaskStore.execute(stored::countDown);
        assertTrue(stored.await(5, TimeUnit.SECONDS));
        TestDriver driver = WorkManagerTestInitHelper.getTestDriver(context);
        assertNotNull(driver);
        driver.setInitialDelayMet(scheduled.get(0).getId());
        awaitRetryQueue();

        assertEquals(1, requests.get());
        assertTrue(DownloadQueue.getDownloaders().stream().noneMatch(item -> item.getId() == 808));
        assertTrue(DownloadTaskStore.load(context).stream().noneMatch(item -> item.downloader().getId() == 808));
    }

    @Test
    public void restoredWaitingTaskSchedulesWakeWhenEarlierWorkerDidNot() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            throw new IOException("Unexpected request before deadline");
        }).build();
        GalleryDownloaderV2 original = new GalleryDownloaderV2(context, "Restored wait", null, 806);
        android.content.ContentValues saved = original.snapshot();
        saved.put("state", "NOT_STARTED");
        saved.put("failure", "RATE_LIMIT");
        saved.put("retry_at", System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(5));
        RetryClockIdentity.Identity identity = RetryClockIdentity.read(context);
        assertNotNull(identity);
        long started = android.os.SystemClock.elapsedRealtime();
        saved.put("retry_duration", TimeUnit.MINUTES.toMillis(5));
        saved.put("retry_elapsed_start", started);
        saved.put("retry_elapsed_deadline", started + TimeUnit.MINUTES.toMillis(5));
        saved.put("retry_boot", identity.boot);
        saved.put("retry_installation", identity.installation);
        assertTrue(DownloadTaskStore.createNow(DownloadTaskStore.generation(), saved));

        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), worker.doWork());

        assertEquals(0, requests.get());
        GalleryDownloaderV2 restored = DownloadQueue.getDownloaders().stream()
            .filter(task -> task.getId() == 806).findFirst().orElseThrow(AssertionError::new);
        assertTrue(restored.isWaitingForRetry());
        List<WorkInfo> scheduled = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("download-retry-806").get(5, TimeUnit.SECONDS);
        assertEquals(1, scheduled.size());
        assertEquals(WorkInfo.State.ENQUEUED, scheduled.get(0).getState());
    }

    @Test
    public void staleWakeDoesNotResumePausedReplacementAfterRestore() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Rate limited").header("Retry-After", "60")
                .body(ResponseBody.create(null, "{}")).build();
        }).build();
        GalleryDownloaderManager oldTask = new GalleryDownloaderManager(context, "Old task", null, 807);
        assertTrue(DownloadQueue.add(oldTask));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        assertEquals(ListenableWorker.Result.success(), worker.doWork());
        List<WorkInfo> scheduled = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("download-retry-807").get(5, TimeUnit.SECONDS);
        assertEquals(1, scheduled.size());

        DownloadTaskStore.restore(null, () -> {
            database.getWritableDatabase().delete(DownloadTaskStore.TABLE_NAME, null, null);
            GalleryDownloaderV2 replacement = new GalleryDownloaderV2(context, "Replacement", null, 807);
            android.content.ContentValues values = replacement.snapshot();
            values.put("state", "PAUSED");
            assertTrue(DownloadTaskStore.createNow(DownloadTaskStore.generation(), values));
        });
        TestDriver driver = WorkManagerTestInitHelper.getTestDriver(context);
        assertNotNull(driver);
        driver.setInitialDelayMet(scheduled.get(0).getId());
        awaitRetryQueue();

        assertEquals(1, requests.get());
        GalleryDownloaderV2 replacement = DownloadQueue.getDownloaders().stream()
            .filter(task -> task.getId() == 807).findFirst().orElseThrow(AssertionError::new);
        assertEquals("Replacement", replacement.getTitle());
        assertEquals(GalleryDownloaderV2.Status.PAUSED, replacement.getStatus());
    }

    @Test
    public void systemStopRequeuesActiveTaskWithoutConsumingItsLastAttempt() throws Exception {
        CountDownLatch requestStarted = new CountDownLatch(1);
        CountDownLatch requestCanceled = new CountDownLatch(1);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requestStarted.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.yield();
            if (chain.call().isCanceled()) requestCanceled.countDown();
            throw new IOException("Interrupted request");
        }).build();
        GalleryDownloaderManager task = new GalleryDownloaderManager(context, "Stopped", null, 804);
        org.robolectric.util.ReflectionHelpers.setField(task.downloader(), "metadataAttempts", 3);
        assertTrue(DownloadQueue.add(task));
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        Thread thread = new Thread(worker::doWork);
        thread.start();
        try {
            assertTrue(requestStarted.await(5, TimeUnit.SECONDS));
            worker.stop(WorkInfo.STOP_REASON_PREEMPT);
            assertTrue(requestCanceled.await(5, TimeUnit.SECONDS));
            thread.join(5000);
            assertFalse(thread.isAlive());
            assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, task.downloader().getStatus());
            assertEquals(3, task.downloader().snapshot().getAsInteger("metadata_attempts").intValue());
        } finally {
            thread.interrupt();
            thread.join(5000);
        }
    }

    @Test
    public void systemStopBeforeRequestStartsReturnsReservedAttempt() {
        GalleryDownloaderV2 task = new GalleryDownloaderV2(context, "Stopped before request", null, 805);
        org.robolectric.util.ReflectionHelpers.setField(task, "status", GalleryDownloaderV2.Status.DOWNLOADING);
        org.robolectric.util.ReflectionHelpers.setField(task, "metadataAttempts", 4);
        org.robolectric.util.ReflectionHelpers.setField(task, "metadataAttemptInFlight", true);

        task.requeueIfRunning();

        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, task.getStatus());
        assertEquals(3, task.snapshot().getAsInteger("metadata_attempts").intValue());
    }

    @Test
    public void interruptedWorkerWaitingForQueueLockRequestsRetry() throws Exception {
        ReentrantLock queueLock = org.robolectric.util.ReflectionHelpers.getStaticField(DownloadGalleryV2.class, "lock");
        DownloadGalleryV2 worker = TestWorkerBuilder.from(context, DownloadGalleryV2.class, Runnable::run).build();
        AtomicReference<ListenableWorker.Result> result = new AtomicReference<>();
        CountDownLatch started = new CountDownLatch(1);
        Thread thread = new Thread(() -> {
            started.countDown();
            result.set(worker.doWork());
        });
        queueLock.lock();
        try {
            thread.start();
            assertTrue(started.await(5, TimeUnit.SECONDS));
            thread.interrupt();
            thread.join(5000);
            assertFalse(thread.isAlive());
            assertEquals(ListenableWorker.Result.retry(), result.get());
        } finally {
            queueLock.unlock();
            thread.interrupt();
            thread.join(5000);
        }
    }

    private void awaitRetryQueue() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            List<WorkInfo> work = WorkManager.getInstance(context).getWorkInfosByTag("download-queue-retry")
                .get(5, TimeUnit.SECONDS);
            if (!work.isEmpty() && work.stream().allMatch(item -> item.getState().isFinished())) return;
            Thread.sleep(25);
        }
        fail("Retry queue worker did not finish");
    }
}
