// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class DeferredDownloadCleanupTest {
    @Test
    public void replacementCancelsOnlyItsOwnPendingDeletion() {
        DeferredDownloadCleanup.Lease first = DeferredDownloadCleanup.register(10);
        DeferredDownloadCleanup.Lease second = DeferredDownloadCleanup.register(11);
        DeferredDownloadCleanup.beforeNewTask(10);
        AtomicBoolean firstDeleted = new AtomicBoolean();
        AtomicBoolean secondDeleted = new AtomicBoolean();

        DeferredDownloadCleanup.finish(10, first, () -> firstDeleted.set(true));
        DeferredDownloadCleanup.finish(11, second, () -> secondDeleted.set(true));

        assertFalse(firstDeleted.get());
        assertTrue(secondDeleted.get());
    }

    @Test
    public void replacementsWaitUntilAnAlreadyStartedDeletionFinishes() throws Exception {
        DeferredDownloadCleanup.Lease lease = DeferredDownloadCleanup.register(12);
        CountDownLatch deleting = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch starting = new CountDownLatch(2);
        ExecutorService workers = Executors.newFixedThreadPool(3);
        try {
            Future<?> cleanup = workers.submit(() -> DeferredDownloadCleanup.finish(12, lease, () -> {
                deleting.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("Cleanup timed out");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(exception);
                }
            }));
            assertTrue(deleting.await(5, TimeUnit.SECONDS));
            Future<?> first = workers.submit(() -> { starting.countDown(); DeferredDownloadCleanup.beforeNewTask(12); });
            Future<?> second = workers.submit(() -> { starting.countDown(); DeferredDownloadCleanup.beforeNewTask(12); });
            assertTrue(starting.await(5, TimeUnit.SECONDS));
            assertFalse(first.isDone());
            assertFalse(second.isDone());
            release.countDown();
            cleanup.get(5, TimeUnit.SECONDS);
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            workers.shutdownNow();
        }
    }

    @Test
    public void registeringAnotherCleanupWaitsForAnAlreadyStartedDeletion() throws Exception {
        DeferredDownloadCleanup.Lease first = DeferredDownloadCleanup.register(13);
        CountDownLatch deleting = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch registering = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<?> cleanup = workers.submit(() -> DeferredDownloadCleanup.finish(13, first, () -> {
                deleting.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("Cleanup timed out");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(exception);
                }
            }));
            assertTrue(deleting.await(5, TimeUnit.SECONDS));
            Future<DeferredDownloadCleanup.Lease> next = workers.submit(() -> {
                registering.countDown();
                return DeferredDownloadCleanup.register(13);
            });
            assertTrue(registering.await(5, TimeUnit.SECONDS));
            try {
                next.get(100, TimeUnit.MILLISECONDS);
                throw new AssertionError("Registration completed during deletion");
            } catch (java.util.concurrent.TimeoutException expected) {
                // The previous deletion still owns the gallery's files.
            }
            release.countDown();
            cleanup.get(5, TimeUnit.SECONDS);
            AtomicBoolean deleted = new AtomicBoolean();
            DeferredDownloadCleanup.finish(13, next.get(5, TimeUnit.SECONDS), () -> deleted.set(true));
            assertTrue(deleted.get());
        } finally {
            release.countDown();
            workers.shutdownNow();
        }
    }
}
