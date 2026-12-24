package com.theskyc.nreader.components.cache;

import com.theskyc.nreader.components.reader.ReaderPrefetchByteBudget;

import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.ResponseBody;
import okio.Buffer;
import okio.BufferedSource;
import okio.Okio;
import okio.Source;
import okio.Timeout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ReaderPrefetchByteLimitInterceptorTest {
    @Test public void failedReadReturnsItsReservedBudget() throws Exception {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(4);
        Source failing = new Source() {
            @Override public long read(Buffer sink, long count) throws IOException {
                throw new IOException("Read failed");
            }
            @Override public Timeout timeout() { return Timeout.NONE; }
            @Override public void close() {}
        };
        ResponseBody body = new ResponseBody() {
            final BufferedSource source = Okio.buffer(failing);
            @Override public MediaType contentType() { return null; }
            @Override public long contentLength() { return -1; }
            @Override public BufferedSource source() { return source; }
        };
        try {
            ReaderPrefetchByteLimitInterceptor.limitBody(body, budget).source().read(new Buffer(), 4);
            fail("Expected the source failure");
        } catch (IOException expected) {
            assertEquals(4, budget.reserveBytes(4));
            budget.finishRead(4, 0);
            assertEquals(0, budget.consumedBytes());
        } finally {
            budget.close();
        }
    }

    @Test public void stalledReadDoesNotBlockBudgetQueries() throws Exception {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(32);
        CountDownLatch readStarted = new CountDownLatch(1);
        CountDownLatch releaseRead = new CountDownLatch(1);
        Source blocking = new Source() {
            @Override public long read(Buffer sink, long count) throws IOException {
                readStarted.countDown();
                try {
                    if (!releaseRead.await(5, TimeUnit.SECONDS)) throw new IOException("Read timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                sink.writeByte('a');
                return 1;
            }
            @Override public Timeout timeout() { return Timeout.NONE; }
            @Override public void close() {}
        };
        ResponseBody body = new ResponseBody() {
            final BufferedSource source = Okio.buffer(blocking);
            @Override public MediaType contentType() { return null; }
            @Override public long contentLength() { return -1; }
            @Override public BufferedSource source() { return source; }
        };
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            ResponseBody limited = ReaderPrefetchByteLimitInterceptor.limitBody(body, budget);
            Future<Long> read = executor.submit(() -> limited.source().read(new Buffer(), 1));
            assertTrue(readStarted.await(2, TimeUnit.SECONDS));
            Future<Long> remaining = executor.submit(budget::remainingBytes);
            assertEquals(32, (long) remaining.get(1, TimeUnit.SECONDS));
            releaseRead.countDown();
            assertEquals(1, (long) read.get(2, TimeUnit.SECONDS));
            assertEquals(1, budget.consumedBytes());
        } finally {
            releaseRead.countDown();
            executor.shutdownNow();
            budget.close();
        }
    }

    @Test public void unknownLengthBodyCannotReadPastSessionBudget() throws Exception {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(4);
        ResponseBody limited = ReaderPrefetchByteLimitInterceptor.limitBody(body("abcdefgh", -1), budget);
        Buffer sink = new Buffer();

        assertEquals(4, limited.source().read(sink, 8192));
        assertEquals("abcd", sink.readUtf8());
        try {
            limited.source().read(sink, 8192);
            fail("Expected the exhausted prefetch budget to stop the stream");
        } catch (IOException expected) {
            assertEquals(4, budget.consumedBytes());
        } finally {
            budget.close();
        }
    }

    @Test public void knownOversizedBodyIsRejectedBeforeReading() throws Exception {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(4);
        try {
            ReaderPrefetchByteLimitInterceptor.limitBody(body("abcdef", 6), budget);
            fail("Expected the known oversized body to be rejected");
        } catch (IOException expected) {
            assertEquals(0, budget.consumedBytes());
        } finally {
            budget.close();
        }
    }

    @Test public void internalBudgetTokenIsRemovedAndCarriedAsRequestTag() {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(4);
        Request request = new Request.Builder().url("https://example.test/image.jpg")
            .header(ReaderPrefetchByteBudget.TOKEN_HEADER, budget.token()).build();

        Request networkRequest = ReaderPrefetchByteLimitInterceptor.requestWithBudgetTag(request, budget);

        assertNull(networkRequest.header(ReaderPrefetchByteBudget.TOKEN_HEADER));
        assertEquals(budget, networkRequest.tag(ReaderPrefetchByteBudget.class));
        assertEquals(request.url(), networkRequest.url());
        budget.close();
    }

    private static ResponseBody body(String value, long contentLength) {
        BufferedSource source = new Buffer().writeUtf8(value);
        return new ResponseBody() {
            @Override public MediaType contentType() { return null; }
            @Override public long contentLength() { return contentLength; }
            @Override public BufferedSource source() { return source; }
        };
    }
}
