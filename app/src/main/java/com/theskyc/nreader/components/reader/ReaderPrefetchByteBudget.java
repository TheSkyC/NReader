// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public final class ReaderPrefetchByteBudget implements AutoCloseable {
    public static final String TOKEN_HEADER = "X-NReader-Prefetch-Token";
    private static final ConcurrentMap<String, ReaderPrefetchByteBudget> ACTIVE = new ConcurrentHashMap<>();

    private final String token = UUID.randomUUID().toString();
    private long limitBytes;
    private long consumedBytes;
    private long reservedBytes;
    private boolean closed;
    private boolean closeCallbackRegistered;
    @Nullable private CloseCallback closeCallback;

    public interface CloseCallback {
        void onClosed(long consumedBytes);
    }

    public ReaderPrefetchByteBudget(long limitBytes) {
        if (limitBytes <= 0) throw new IllegalArgumentException("Prefetch byte budget must be positive");
        this.limitBytes = limitBytes;
        ACTIVE.put(token, this);
    }

    public String token() {
        return token;
    }

    @Nullable
    public static ReaderPrefetchByteBudget find(String token) {
        return ACTIVE.get(token);
    }

    public synchronized void setLimit(long limitBytes) {
        if (limitBytes < 0) throw new IllegalArgumentException("Prefetch byte budget cannot be negative");
        this.limitBytes = limitBytes;
    }

    public synchronized long remainingBytes() {
        return closed || consumedBytes >= limitBytes ? 0 : limitBytes - consumedBytes;
    }

    public synchronized long consumedBytes() {
        return consumedBytes;
    }

    public synchronized void recordConsumed(long bytes) {
        if (bytes <= 0) return;
        consumedBytes = consumedBytes > Long.MAX_VALUE - bytes
            ? Long.MAX_VALUE : consumedBytes + bytes;
    }

    public synchronized long reserveBytes(long requestedBytes) {
        if (requestedBytes <= 0) return 0;
        long remaining = remainingBytes();
        if (reservedBytes >= remaining) return 0;
        long reserved = Math.min(requestedBytes, remaining - reservedBytes);
        reservedBytes += reserved;
        return reserved;
    }

    public void finishRead(long reserved, long consumed) {
        CloseCallback callback = null;
        long finalConsumed = 0;
        synchronized (this) {
            if (reserved <= 0 || reserved > reservedBytes || consumed < 0 || consumed > reserved)
                throw new IllegalArgumentException("Invalid prefetch byte reservation");
            reservedBytes -= reserved;
            consumedBytes = saturatedAdd(consumedBytes, consumed);
            if (closed && reservedBytes == 0 && closeCallback != null) {
                callback = closeCallback;
                closeCallback = null;
                finalConsumed = consumedBytes;
            }
        }
        if (callback != null) callback.onClosed(finalConsumed);
    }

    @Override
    public void close() {
        closeInternal(null);
    }

    public void closeAndNotify(@NonNull CloseCallback callback) {
        closeInternal(callback);
    }

    private void closeInternal(@Nullable CloseCallback callback) {
        CloseCallback callbackNow = null;
        long finalConsumed = 0;
        boolean removeFromActive = false;
        synchronized (this) {
            if (!closed) {
                closed = true;
                removeFromActive = true;
            }
            if (callback != null) {
                if (closeCallbackRegistered) return;
                closeCallbackRegistered = true;
                if (reservedBytes == 0) {
                    callbackNow = callback;
                    finalConsumed = consumedBytes;
                } else {
                    closeCallback = callback;
                }
            }
        }
        if (removeFromActive) ACTIVE.remove(token, this);
        if (callbackNow != null) callbackNow.onClosed(finalConsumed);
    }

    private static long saturatedAdd(long total, long increment) {
        return total > Long.MAX_VALUE - increment ? Long.MAX_VALUE : total + increment;
    }
}
