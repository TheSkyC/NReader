package com.theskyc.nreader.components.reader;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ReaderPrefetchByteBudgetTest {
    @Test public void concurrentReservationsRespectLimitAndReturnUnusedBytes() {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(10);
        assertEquals(6, budget.reserveBytes(6));
        assertEquals(4, budget.reserveBytes(6));
        assertEquals(0, budget.reserveBytes(1));
        budget.finishRead(4, 2);
        assertEquals(2, budget.reserveBytes(6));
        budget.setLimit(5);
        assertEquals(0, budget.reserveBytes(1));
        budget.finishRead(6, 1);
        budget.finishRead(2, 0);
        assertEquals(3, budget.consumedBytes());
        assertEquals(2, budget.reserveBytes(3));
        budget.finishRead(2, 0);
        budget.close();
    }

    @Test public void consumedBytesAccumulateAcrossLimitChangesAndCloseTheSession() {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(16);
        String token = budget.token();
        assertSame(budget, ReaderPrefetchByteBudget.find(token));
        assertEquals(16, budget.remainingBytes());

        budget.recordConsumed(6);
        budget.setLimit(8);
        assertEquals(2, budget.remainingBytes());
        budget.setLimit(32);
        assertEquals(26, budget.remainingBytes());
        assertEquals(6, budget.consumedBytes());

        budget.close();
        assertEquals(0, budget.remainingBytes());
        assertNull(ReaderPrefetchByteBudget.find(token));
    }

    @Test public void closeReportsBytesFromOutstandingReadsAfterTheySettle() {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(16);
        List<Long> closedBytes = new ArrayList<>();
        assertEquals(6, budget.reserveBytes(6));
        assertEquals(4, budget.reserveBytes(4));

        budget.closeAndNotify(closedBytes::add);
        assertTrue(closedBytes.isEmpty());

        budget.finishRead(6, 3);
        assertTrue(closedBytes.isEmpty());
        budget.finishRead(4, 2);

        assertEquals(1, closedBytes.size());
        assertEquals(Long.valueOf(5), closedBytes.get(0));
        assertNull(ReaderPrefetchByteBudget.find(budget.token()));
    }

    @Test public void closeReportsOutstandingBytesAlongsidePreviouslyConsumedBytes() {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(16);
        budget.recordConsumed(7);
        assertEquals(5, budget.reserveBytes(5));
        List<Long> closedBytes = new ArrayList<>();

        budget.closeAndNotify(closedBytes::add);
        budget.finishRead(5, 3);
        budget.closeAndNotify(closedBytes::add);

        assertEquals(1, closedBytes.size());
        assertEquals(Long.valueOf(10), closedBytes.get(0));
    }

    @Test public void closeNotifiesImmediatelyWhenNoReadIsOutstanding() {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(16);
        budget.recordConsumed(7);
        List<Long> closedBytes = new ArrayList<>();

        budget.closeAndNotify(closedBytes::add);

        assertEquals(1, closedBytes.size());
        assertEquals(Long.valueOf(7), closedBytes.get(0));
    }

    @Test public void closeNotificationCanBeAttachedAfterClose() {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(16);
        assertEquals(5, budget.reserveBytes(5));
        budget.close();
        List<Long> closedBytes = new ArrayList<>();

        budget.closeAndNotify(closedBytes::add);
        budget.finishRead(5, 3);

        assertEquals(1, closedBytes.size());
        assertEquals(Long.valueOf(3), closedBytes.get(0));
    }

    @Test public void closingConcurrentlyWithReadCompletionNotifiesOnce() throws Exception {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(16);
        assertEquals(5, budget.reserveBytes(5));
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger callbackCount = new AtomicInteger();
        AtomicLong closedBytes = new AtomicLong(-1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<?> finishRead = executor.submit(() -> {
                start.await();
                budget.finishRead(5, 3);
                return null;
            });
            Future<?> close = executor.submit(() -> {
                start.await();
                budget.closeAndNotify(bytes -> {
                    closedBytes.set(bytes);
                    callbackCount.incrementAndGet();
                });
                return null;
            });
            start.countDown();
            finishRead.get(5, TimeUnit.SECONDS);
            close.get(5, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        assertEquals(1, callbackCount.get());
        assertEquals(3, closedBytes.get());
    }
}
