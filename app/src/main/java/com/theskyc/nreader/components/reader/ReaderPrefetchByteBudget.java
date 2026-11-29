// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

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

    public synchronized void finishRead(long reserved, long consumed) {
        if (reserved <= 0 || reserved > reservedBytes || consumed < 0 || consumed > reserved)
            throw new IllegalArgumentException("Invalid prefetch byte reservation");
        reservedBytes -= reserved;
        recordConsumed(consumed);
    }

    @Override
    public void close() {
        synchronized (this) {
            closed = true;
        }
        ACTIVE.remove(token, this);
    }
}
