// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.feedback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class FeedbackQueueTest {
    @Test
    public void duplicateReplacesMessageAndRefreshesExpiryWithoutGrowingQueue() {
        FeedbackQueue queue = new FeedbackQueue(2);
        assertTrue(queue.offer(message("first", "favorite", FeedbackMessage.Priority.ROUTINE, 100), 10));
        assertTrue(queue.offer(message("updated", "favorite", FeedbackMessage.Priority.NORMAL, 100), 50));

        assertEquals(1, queue.size(149));
        FeedbackQueue.ScheduledMessage result = queue.poll(149);
        assertNotNull(result);
        assertEquals("updated", result.message.text);
        assertEquals(1, result.remainingLifetime(149));
    }

    @Test
    public void expiredMessagesAreRemovedBeforePolling() {
        FeedbackQueue queue = new FeedbackQueue();
        queue.offer(message("old", null, FeedbackMessage.Priority.IMPORTANT, 50), 0);
        queue.offer(message("current", null, FeedbackMessage.Priority.ROUTINE, 100), 25);

        assertEquals("current", queue.poll(50).message.text);
        assertNull(queue.poll(50));
    }

    @Test
    public void higherPriorityMessageEvictsLowestAndIsDeliveredFirst() {
        FeedbackQueue queue = new FeedbackQueue(2);
        queue.offer(message("routine", "routine", FeedbackMessage.Priority.ROUTINE, 1000), 0);
        queue.offer(message("normal", "normal", FeedbackMessage.Priority.NORMAL, 1000), 0);

        assertTrue(queue.offer(message("important", "important", FeedbackMessage.Priority.IMPORTANT, 1000), 1));
        assertEquals("important", queue.poll(1).message.text);
        assertEquals("normal", queue.poll(1).message.text);
    }

    @Test
    public void lowerPriorityMessageIsDroppedWhenQueueIsFull() {
        FeedbackQueue queue = new FeedbackQueue(1);
        queue.offer(message("important", null, FeedbackMessage.Priority.IMPORTANT, 1000), 0);

        assertFalse(queue.offer(message("routine", null, FeedbackMessage.Priority.ROUTINE, 1000), 1));
        assertEquals("important", queue.poll(1).message.text);
    }

    @Test
    public void navigationClearsOnlyMessagesThatCannotCrossScreens() {
        FeedbackQueue queue = new FeedbackQueue();
        queue.offer(message("local", "local", FeedbackMessage.Priority.NORMAL, 1000, false), 0);
        queue.offer(message("portable", "portable", FeedbackMessage.Priority.NORMAL, 1000, true), 0);

        queue.removeNavigationBoundMessages();

        assertEquals(1, queue.size(1));
        assertEquals("portable", queue.poll(1).message.text);
    }

    @Test
    public void cancellationRemovesOnlyMatchingPendingMessage() {
        FeedbackQueue queue = new FeedbackQueue();
        queue.offer(message("retry", "request", FeedbackMessage.Priority.NORMAL, 1000), 0);
        queue.offer(message("saved", "save", FeedbackMessage.Priority.NORMAL, 1000), 0);

        queue.removeByKey("request");

        assertEquals("saved", queue.poll(1).message.text);
        assertNull(queue.poll(1));
    }

    @Test
    public void discardedMessagesAreReportedForEveryQueueRemovalPath() {
        List<String> discarded = new ArrayList<>();
        FeedbackQueue queue = new FeedbackQueue(2, message -> discarded.add(message.text));
        queue.offer(message("replaced", "same", FeedbackMessage.Priority.NORMAL, 1000), 0);
        queue.offer(message("replacement", "same", FeedbackMessage.Priority.NORMAL, 1000), 1);
        queue.offer(message("expired", null, FeedbackMessage.Priority.ROUTINE, 1), 1);
        queue.offer(message("important", null, FeedbackMessage.Priority.IMPORTANT, 1000), 2);
        queue.offer(message("evicted", null, FeedbackMessage.Priority.NORMAL, 1000), 3);
        queue.offer(message("rejected", null, FeedbackMessage.Priority.ROUTINE, 1000), 4);
        queue.clear();
        queue.offer(message("canceled", "cancel", FeedbackMessage.Priority.NORMAL, 1000), 5);
        queue.removeByKey("cancel");
        queue.offer(message("navigation", null, FeedbackMessage.Priority.NORMAL, 1000), 5);
        queue.removeNavigationBoundMessages();

        assertEquals(Arrays.asList("replaced", "expired", "replacement", "rejected", "important",
            "evicted", "canceled", "navigation"), discarded);
    }

    @Test
    public void completionRunsOnlyOnceAndWaitsForAnActionInProgress() {
        AtomicInteger calls = new AtomicInteger();
        FeedbackMessage message = new FeedbackMessage("Stopped", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, null, 1000, false, "Undo", ignored -> { }, calls::incrementAndGet);
        message.beginAction();
        assertNull(message.dismissWithoutAction());
        Runnable callback = message.endAction(false);
        assertNotNull(callback);
        callback.run();
        assertNull(message.dismissWithoutAction());
        assertEquals(1, calls.get());
    }

    @Test
    public void successfulActionSuppressesPendingDismissal() {
        AtomicInteger calls = new AtomicInteger();
        FeedbackMessage message = new FeedbackMessage("Stopped", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, null, 1000, false, "Undo", ignored -> { }, calls::incrementAndGet);
        message.beginAction();
        assertNull(message.dismissWithoutAction());
        assertNull(message.endAction(true));
        assertNull(message.dismissWithoutAction());
        assertEquals(0, calls.get());
    }

    private static FeedbackMessage message(String text, String key,
            FeedbackMessage.Priority priority, long lifetime) {
        return message(text, key, priority, lifetime, false);
    }

    private static FeedbackMessage message(String text, String key,
            FeedbackMessage.Priority priority, long lifetime, boolean deliverAfterNavigation) {
        return new FeedbackMessage(text, FeedbackMessage.Category.NEUTRAL, priority,
            key, lifetime, deliverAfterNavigation, null, null);
    }
}
