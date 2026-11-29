package com.theskyc.nreader.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class ListRequestCoalescerTest {
    private static final String URL = "https://example.test/api/v2/search?query=shared";

    @Test
    public void cancelingFirstSubscriberDoesNotCancelSharedCall() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch followerJoined = new CountDownLatch(1);
        AtomicInteger requests = new AtomicInteger();
        AtomicBoolean firstCanceled = new AtomicBoolean();
        AtomicReference<Call> call = new AtomicReference<>();
        AtomicReference<ListRequestCoalescer.Lease> firstLease = new AtomicReference<>();
        AtomicReference<ListRequestCoalescer.Lease> followerLease = new AtomicReference<>();
        AtomicReference<ListRequestCoalescer.Result> followerResult = new AtomicReference<>();
        AtomicReference<Throwable> firstError = new AtomicReference<>();
        AtomicReference<Throwable> followerError = new AtomicReference<>();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            call.set(chain.call());
            entered.countDown();
            await(release);
            return response(chain.request(), "shared body");
        }).build();

        Thread first = new Thread(() -> execute(client, "account-a", firstCanceled,
            firstLease, new AtomicReference<>(), firstError));
        first.start();
        assertTrue(entered.await(5, TimeUnit.SECONDS));

        Thread follower = new Thread(() -> execute(client, "account-a", new AtomicBoolean(),
            followerLease, followerResult, followerError, followerJoined));
        follower.start();
        assertTrue(followerJoined.await(5, TimeUnit.SECONDS));

        firstCanceled.set(true);
        firstLease.get().cancel();
        assertFalse(call.get().isCanceled());
        release.countDown();
        first.join(5000);
        follower.join(5000);

        assertFalse(first.isAlive());
        assertFalse(follower.isAlive());
        assertTrue(firstError.get() instanceof IOException);
        assertEquals(1, requests.get());
        assertNotNull(followerResult.get());
        assertEquals("shared body", followerResult.get().body);
        assertTrue(followerError.get() == null);
    }

    @Test
    public void differentAccountScopesDoNotShareNetworkResults() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            int request = requests.incrementAndGet();
            return response(chain.request(), "response-" + request);
        }).build();

        ListRequestCoalescer.Result first = request(client, "account-a");
        ListRequestCoalescer.Result second = request(client, "account-b");

        assertEquals(2, requests.get());
        assertEquals("response-1", first.body);
        assertEquals("response-2", second.body);
    }

    @Test
    public void completedResponseIsNotRetainedForLaterRequests() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            int request = requests.incrementAndGet();
            return response(chain.request(), "response-" + request);
        }).build();

        ListRequestCoalescer.Result first = request(client, "account-a");
        ListRequestCoalescer.Result second = request(client, "account-a");

        assertEquals(2, requests.get());
        assertEquals("response-1", first.body);
        assertEquals("response-2", second.body);
    }

    @Test
    public void cancelingLastSubscriberCancelsUnderlyingCall() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Call> call = new AtomicReference<>();
        AtomicReference<ListRequestCoalescer.Lease> lease = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        AtomicBoolean canceled = new AtomicBoolean();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            call.set(chain.call());
            entered.countDown();
            await(release);
            return response(chain.request(), "unused");
        }).build();

        Thread request = new Thread(() -> execute(client, "account-a", canceled,
            lease, new AtomicReference<>(), error));
        request.start();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        canceled.set(true);
        lease.get().cancel();

        assertTrue(call.get().isCanceled());
        release.countDown();
        request.join(5000);
        assertFalse(request.isAlive());
        assertTrue(error.get() instanceof IOException);
    }

    private static ListRequestCoalescer.Result request(OkHttpClient client, String identity) throws IOException {
        AtomicReference<ListRequestCoalescer.Result> result = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        execute(client, identity, new AtomicBoolean(), new AtomicReference<>(), result, error);
        if (error.get() instanceof IOException) throw (IOException) error.get();
        if (error.get() != null) throw new AssertionError(error.get());
        return result.get();
    }

    private static void execute(OkHttpClient client, String identity, AtomicBoolean canceled,
                                AtomicReference<ListRequestCoalescer.Lease> lease,
                                AtomicReference<ListRequestCoalescer.Result> result,
                                AtomicReference<Throwable> error) {
        execute(client, identity, canceled, lease, result, error, null);
    }

    private static void execute(OkHttpClient client, String identity, AtomicBoolean canceled,
                                AtomicReference<ListRequestCoalescer.Lease> lease,
                                AtomicReference<ListRequestCoalescer.Result> result,
                                AtomicReference<Throwable> error, CountDownLatch joined) {
        try {
            result.set(ListRequestCoalescer.execute(URL, identity, 1, 1, client,
                new Request.Builder().url(URL).build(), canceled::get, activeLease -> {
                    lease.set(activeLease);
                    if (joined != null) joined.countDown();
                }));
        } catch (Throwable exception) {
            error.set(exception);
        }
    }

    private static Response response(Request request, String body) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
            .message("OK").body(ResponseBody.create(body, null)).build();
    }

    private static void await(CountDownLatch latch) throws IOException {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException(error);
        }
    }
}
