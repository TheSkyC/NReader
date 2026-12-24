// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Shares only overlapping list network reads; cache and result delivery remain per request. */
final class ListRequestCoalescer {
    private static final Object LOCK = new Object();
    private static final Map<Key, Entry> ENTRIES = new HashMap<>();

    static final class Result {
        final int responseCode;
        final String retryAfter;
        final String body;

        Result(int responseCode, String retryAfter, String body) {
            this.responseCode = responseCode;
            this.retryAfter = retryAfter;
            this.body = body;
        }
    }

    static final class Lease {
        private final Key key;
        private final Entry entry;
        private boolean released;

        private Lease(Key key, Entry entry) {
            this.key = key;
            this.entry = entry;
        }

        void cancel() {
            synchronized (LOCK) {
                if (released) return;
                released = true;
                entry.subscribers--;
                if (entry.subscribers == 0) {
                    ENTRIES.remove(key, entry);
                    if (entry.call != null) entry.call.cancel();
                }
            }
        }

        void release() {
            cancel();
        }
    }

    private static final class Entry {
        final CompletableFuture<Result> result = new CompletableFuture<>();
        int subscribers;
        Call call;
    }

    private static final class Key {
        final String url;
        final String identityScope;
        final long authGeneration;
        final long sourceGeneration;
        final OkHttpClient client;

        Key(String url, String identityScope, long authGeneration, long sourceGeneration, OkHttpClient client) {
            this.url = url;
            this.identityScope = identityScope;
            this.authGeneration = authGeneration;
            this.sourceGeneration = sourceGeneration;
            this.client = client;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Key)) return false;
            Key key = (Key) other;
            return authGeneration == key.authGeneration && sourceGeneration == key.sourceGeneration
                && client == key.client && url.equals(key.url) && identityScope.equals(key.identityScope);
        }

        @Override public int hashCode() {
            int result = 31 * url.hashCode() + identityScope.hashCode();
            result = 31 * result + Long.hashCode(authGeneration);
            result = 31 * result + Long.hashCode(sourceGeneration);
            return 31 * result + System.identityHashCode(client);
        }
    }

    private ListRequestCoalescer() {
    }

    @NonNull
    static Result execute(@NonNull String url, @NonNull String identityScope, long authGeneration,
                          long sourceGeneration, @NonNull OkHttpClient client, @NonNull Request request,
                          @NonNull BooleanSupplier canceled, @NonNull Consumer<Lease> onLease)
        throws IOException {
        Key key = new Key(url, identityScope, authGeneration, sourceGeneration, client);
        Entry entry;
        Lease lease;
        boolean leader;
        synchronized (LOCK) {
            entry = ENTRIES.get(key);
            leader = entry == null;
            if (leader) {
                entry = new Entry();
                ENTRIES.put(key, entry);
            }
            entry.subscribers++;
            lease = new Lease(key, entry);
            if (leader) entry.call = client.newCall(request);
            onLease.accept(lease);
        }

        if (canceled.getAsBoolean()) lease.cancel();

        if (leader) perform(key, entry);
        while (true) {
            if (canceled.getAsBoolean()) throw new IOException("List request was canceled");
            try {
                Result shared = entry.result.get(50, TimeUnit.MILLISECONDS);
                return shared;
            } catch (TimeoutException ignored) {
                // Check this subscriber's cancellation without canceling other subscribers.
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException("List request was interrupted", error);
            } catch (ExecutionException error) {
                Throwable cause = error.getCause();
                if (cause instanceof IOException) throw (IOException) cause;
                if (cause instanceof RuntimeException) throw (RuntimeException) cause;
                throw new IOException("List request failed", cause);
        }
        }
    }

    private static void perform(Key key, Entry entry) {
        try {
            try (Response response = entry.call.execute()) {
                Result result = new Result(response.code(), response.header("Retry-After"),
                    InspectorV3.readListResponseBody(response));
                removeCompletedEntry(key, entry);
                entry.result.complete(result);
            }
        } catch (IOException | RuntimeException error) {
            removeCompletedEntry(key, entry);
            entry.result.completeExceptionally(error);
        }
    }

    private static void removeCompletedEntry(Key key, Entry entry) {
        synchronized (LOCK) {
            ENTRIES.remove(key, entry);
        }
    }
}
