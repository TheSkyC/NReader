package com.theskyc.nreader.components.reader;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class ReaderPrefetchQueueTest {
    @Test public void keepsTwoRequestsActiveAndCancelsStaleWindow() {
        List<Integer> started = new ArrayList<>();
        List<Integer> cancelled = new ArrayList<>();
        List<ReaderPrefetchQueue.Completion> completions = new ArrayList<>();
        ReaderPrefetchQueue queue = new ReaderPrefetchQueue((page, key, complete) -> {
            started.add(page);
            completions.add(complete);
            return () -> {
                cancelled.add(page);
                return true;
            };
        });

        queue.update(Arrays.asList(request(1), request(2), request(3)));
        assertEquals(Arrays.asList(1, 2), started);
        assertEquals(1, queue.pendingCount());
        completions.get(0).finish(true);
        assertEquals(Arrays.asList(1, 2, 3), started);
        queue.update(Arrays.asList(request(4)));
        assertEquals(Arrays.asList(2, 3), cancelled);
        assertEquals(1, queue.activeCount());
        assertEquals(0, queue.pendingCount());
        assertEquals(2, queue.cancelledCount());
    }

    @Test public void completedRequestIsNotStartedAgainUntilItsSourceChanges() {
        List<Integer> started = new ArrayList<>();
        List<ReaderPrefetchQueue.Completion> completions = new ArrayList<>();
        ReaderPrefetchQueue queue = new ReaderPrefetchQueue((page, key, complete) -> {
            started.add(page);
            completions.add(complete);
            return () -> false;
        });
        queue.update(Arrays.asList(request(1)));
        completions.get(0).finish(true);
        queue.update(Arrays.asList(request(1)));
        assertEquals(Arrays.asList(1), started);
        queue.update(Arrays.asList(new ReaderPrefetchQueue.Request(1, "changed")));
        assertEquals(Arrays.asList(1, 1), started);
    }

    @Test public void countsOnlyCancellationsAcceptedByTheBackend() {
        ReaderPrefetchQueue queue = new ReaderPrefetchQueue((page, key, complete) -> () -> false);
        queue.update(Arrays.asList(request(1)));
        queue.update(java.util.Collections.emptyList());

        assertEquals(0, queue.cancelledCount());
    }

    @Test public void failedRequestRetriesOnNextWindowWithoutBlockingOtherPages() {
        List<Integer> started = new ArrayList<>();
        List<ReaderPrefetchQueue.Completion> completions = new ArrayList<>();
        ReaderPrefetchQueue queue = new ReaderPrefetchQueue((page, key, complete) -> {
            started.add(page);
            completions.add(complete);
            return () -> true;
        });
        queue.update(Arrays.asList(request(1), request(2), request(3)));
        completions.get(0).finish(false);
        assertEquals(Arrays.asList(1, 2, 3), started);
        queue.update(Arrays.asList(request(1), request(2), request(3)));
        assertEquals(1, queue.pendingCount());
        completions.get(1).finish(true);
        assertEquals(Arrays.asList(1, 2, 3, 1), started);
        completions.get(0).finish(true);
        assertEquals(2, queue.activeCount());
    }

    @Test public void synchronousFailureDoesNotRetryUntilWindowChanges() {
        List<Integer> started = new ArrayList<>();
        ReaderPrefetchQueue queue = new ReaderPrefetchQueue((page, key, complete) -> {
            started.add(page);
            complete.finish(false);
            return () -> false;
        });
        queue.update(Arrays.asList(request(1), request(2)));
        assertEquals(Arrays.asList(1, 2), started);
        assertEquals(0, queue.activeCount());
        queue.update(Arrays.asList(request(1)));
        assertEquals(Arrays.asList(1, 2, 1), started);
    }

    private static ReaderPrefetchQueue.Request request(int page) {
        return new ReaderPrefetchQueue.Request(page, "source-" + page);
    }
}
