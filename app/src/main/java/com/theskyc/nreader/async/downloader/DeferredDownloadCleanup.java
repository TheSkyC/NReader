// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Coordinates delayed cancellation cleanup with replacement downloads. */
final class DeferredDownloadCleanup {
    static final class Lease {
        private final AtomicBoolean invalidated = new AtomicBoolean();
    }

    private static final Map<Integer, WeakReference<Lease>> pending = new ConcurrentHashMap<>();

    private DeferredDownloadCleanup() { }

    static Lease register(int id) {
        removeCollected();
        Lease lease = new Lease();
        WeakReference<Lease> replacement = new WeakReference<>(lease);
        while (true) {
            WeakReference<Lease> previous = pending.putIfAbsent(id, replacement);
            if (previous == null) return lease;
            invalidateAndWait(previous.get());
            if (pending.replace(id, previous, replacement)) return lease;
        }
    }

    static void beforeNewTask(int id) {
        removeCollected();
        while (true) {
            WeakReference<Lease> reference = pending.get(id);
            if (reference == null) return;
            invalidateAndWait(reference.get());
            pending.remove(id, reference);
        }
    }

    static boolean hasPending(int id) {
        return pending.containsKey(id);
    }

    private static void invalidateAndWait(Lease lease) {
        if (lease == null) return;
        lease.invalidated.set(true);
        synchronized (lease) {
            // Wait for an already-started deletion before transferring ownership.
        }
    }

    static void discard(int id, Lease lease) {
        if (lease == null) return;
        lease.invalidated.set(true);
    }

    static void finish(int id, Lease lease, Runnable delete) {
        try {
            synchronized (lease) {
                WeakReference<Lease> reference = pending.get(id);
                if (reference != null && reference.get() == lease && !lease.invalidated.get()) delete.run();
            }
        } finally {
            WeakReference<Lease> reference = pending.get(id);
            if (reference != null && reference.get() == lease) pending.remove(id, reference);
        }
    }

    private static void removeCollected() {
        for (Map.Entry<Integer, WeakReference<Lease>> entry : pending.entrySet()) {
            if (entry.getValue().get() == null) pending.remove(entry.getKey(), entry.getValue());
        }
    }
}
