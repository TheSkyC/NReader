// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.feedback;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;

/** Small in-memory queue for short-lived foreground feedback. */
public final class FeedbackQueue {
    public static final int DEFAULT_CAPACITY = 5;

    public static final class ScheduledMessage {
        @NonNull public final FeedbackMessage message;
        public final long expiresAtMillis;

        ScheduledMessage(@NonNull FeedbackMessage message, long expiresAtMillis) {
            this.message = message;
            this.expiresAtMillis = expiresAtMillis;
        }

        public long remainingLifetime(long nowMillis) {
            return Math.max(0, expiresAtMillis - nowMillis);
        }
    }

    private final int capacity;
    private final Consumer<FeedbackMessage> onDiscarded;
    private final List<ScheduledMessage> pending = new ArrayList<>();

    public FeedbackQueue() {
        this(DEFAULT_CAPACITY);
    }

    public FeedbackQueue(int capacity) {
        this(capacity, ignored -> { });
    }

    // Called under the queue lock; the consumer must not run external callbacks or reenter the queue.
    FeedbackQueue(int capacity, @NonNull Consumer<FeedbackMessage> onDiscarded) {
        if (capacity <= 0) throw new IllegalArgumentException("Queue capacity must be positive");
        this.capacity = capacity;
        this.onDiscarded = onDiscarded;
    }

    public synchronized boolean offer(@NonNull FeedbackMessage message, long nowMillis) {
        return offer(new ScheduledMessage(message, saturatedAdd(nowMillis, message.lifetimeMillis)), nowMillis);
    }

    synchronized boolean offer(@NonNull ScheduledMessage scheduled, long nowMillis) {
        removeExpired(nowMillis);
        FeedbackMessage message = scheduled.message;
        if (scheduled.expiresAtMillis <= nowMillis) {
            onDiscarded.accept(message);
            return false;
        }
        if (message.deduplicationKey != null) {
            for (int index = 0; index < pending.size(); index++) {
                ScheduledMessage existing = pending.get(index);
                if (message.deduplicationKey.equals(existing.message.deduplicationKey)) {
                    pending.set(index, scheduled);
                    if (existing.message != message) onDiscarded.accept(existing.message);
                    return true;
                }
            }
        }
        if (pending.size() == capacity) {
            int lowestIndex = lowestPriorityIndex();
            if (message.priority.ordinal() < pending.get(lowestIndex).message.priority.ordinal()) {
                onDiscarded.accept(message);
                return false;
            }
            onDiscarded.accept(pending.remove(lowestIndex).message);
        }
        pending.add(scheduled);
        return true;
    }

    @Nullable
    public synchronized ScheduledMessage poll(long nowMillis) {
        removeExpired(nowMillis);
        if (pending.isEmpty()) return null;
        int highestIndex = 0;
        for (int index = 1; index < pending.size(); index++) {
            if (pending.get(index).message.priority.ordinal()
                > pending.get(highestIndex).message.priority.ordinal()) highestIndex = index;
        }
        return pending.remove(highestIndex);
    }

    public synchronized void removeNavigationBoundMessages() {
        Iterator<ScheduledMessage> iterator = pending.iterator();
        while (iterator.hasNext()) {
            FeedbackMessage message = iterator.next().message;
            if (!message.deliverAfterNavigation) {
                iterator.remove();
                onDiscarded.accept(message);
            }
        }
    }

    public synchronized void removeByKey(@NonNull String key) {
        Iterator<ScheduledMessage> iterator = pending.iterator();
        while (iterator.hasNext()) {
            FeedbackMessage message = iterator.next().message;
            if (key.equals(message.deduplicationKey)) {
                iterator.remove();
                onDiscarded.accept(message);
            }
        }
    }

    public synchronized void clear() {
        for (ScheduledMessage scheduled : pending) onDiscarded.accept(scheduled.message);
        pending.clear();
    }

    public synchronized int size(long nowMillis) {
        removeExpired(nowMillis);
        return pending.size();
    }

    synchronized long nextExpiry(long nowMillis) {
        removeExpired(nowMillis);
        long next = Long.MAX_VALUE;
        for (ScheduledMessage scheduled : pending) next = Math.min(next, scheduled.expiresAtMillis);
        return next;
    }

    private int lowestPriorityIndex() {
        int lowestIndex = 0;
        for (int index = 1; index < pending.size(); index++) {
            if (pending.get(index).message.priority.ordinal()
                < pending.get(lowestIndex).message.priority.ordinal()) lowestIndex = index;
        }
        return lowestIndex;
    }

    private void removeExpired(long nowMillis) {
        Iterator<ScheduledMessage> iterator = pending.iterator();
        while (iterator.hasNext()) {
            ScheduledMessage scheduled = iterator.next();
            if (scheduled.expiresAtMillis <= nowMillis) {
                iterator.remove();
                onDiscarded.accept(scheduled.message);
            }
        }
    }

    private static long saturatedAdd(long left, long right) {
        if (right > 0 && left > Long.MAX_VALUE - right) return Long.MAX_VALUE;
        return left + right;
    }
}
