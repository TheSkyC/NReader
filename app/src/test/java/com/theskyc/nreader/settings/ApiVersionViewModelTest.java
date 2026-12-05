// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ApiVersionViewModelTest {
    private Application application;
    private ApiVersionViewModel model;

    @Before public void setUp() {
        application = RuntimeEnvironment.getApplication();
        application.getSharedPreferences("api_version_check", 0).edit().clear().commit();
    }

    @After public void tearDown() {
        if (model != null) model.onCleared();
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue("Timed out waiting for state", condition.getAsBoolean());
    }

    @Test public void coalescesChecksAndRetainsSuccessfulHistoryAfterInvalidResponse() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger requests = new AtomicInteger();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            int request = requests.incrementAndGet();
            if (request == 1) {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Timed out");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException(exception);
                }
            }
            String body = request == 1
                ? "{\"openapi\":\"3.1.0\",\"info\":{\"title\":\"API\",\"version\":\"2.0.0+new\"},\"paths\":{}}" : "{}";
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(ResponseBody.create(null, body)).build();
        }).build();
        model = new ApiVersionViewModel(application, new ApiVersionCheck(client));
        await(() -> model.state().getValue().status == ApiVersionViewModel.Status.NOT_CHECKED);
        model.checkNow();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        model.checkNow();
        assertEquals(ApiVersionViewModel.Status.CHECKING, model.state().getValue().status);
        release.countDown();
        await(() -> model.state().getValue().status == ApiVersionViewModel.Status.DIFFERENT);
        assertEquals(1, requests.get());
        long checkedAt = model.state().getValue().lastCheckedAt;
        assertTrue(checkedAt > 0);
        model.checkNow();
        await(() -> model.state().getValue().status == ApiVersionViewModel.Status.INVALID);
        assertEquals("2.0.0+new", model.state().getValue().lastVersion);
        assertEquals(checkedAt, model.state().getValue().lastCheckedAt);
        model.onCleared();
        model = new ApiVersionViewModel(application, new ApiVersionCheck(client));
        await(() -> model.state().getValue().status == ApiVersionViewModel.Status.DIFFERENT);
        assertEquals("2.0.0+new", model.state().getValue().lastVersion);
        assertEquals(checkedAt, model.state().getValue().lastCheckedAt);
    }

    @Test public void closingDuringCheckDoesNotStoreLateResponse() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            entered.countDown();
            try { release.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(ResponseBody.create(null,
                    "{\"openapi\":\"3.1.0\",\"info\":{\"title\":\"API\",\"version\":\"2.0.0+new\"},\"paths\":{}}"))
                .build();
        }).build();
        model = new ApiVersionViewModel(application, new ApiVersionCheck(client));
        await(() -> model.state().getValue().status == ApiVersionViewModel.Status.NOT_CHECKED);
        model.checkNow();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        model.onCleared();
        model = null;
        release.countDown();
        model = new ApiVersionViewModel(application, new ApiVersionCheck(client));
        await(() -> model.state().getValue().status == ApiVersionViewModel.Status.NOT_CHECKED);
        assertNull(model.state().getValue().lastVersion);
    }

    @Test public void reportsHttpStatusAndPreservesLastSuccessfulHistory() throws Exception {
        String baseline = ApiVersionCheck.bundledVersion(application);
        long checkedAt = System.currentTimeMillis() - 1000;
        application.getSharedPreferences("api_version_check", 0).edit()
            .putString("version", baseline).putLong("checked_at", checkedAt).commit();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Too Many Requests").body(ResponseBody.create(null, "ignored")).build()
        ).build();
        model = new ApiVersionViewModel(application, new ApiVersionCheck(client));
        await(() -> model.state().getValue().status == ApiVersionViewModel.Status.SAME);

        model.checkNow();
        await(() -> model.state().getValue().status == ApiVersionViewModel.Status.FAILED);

        ApiVersionViewModel.State failed = model.state().getValue();
        assertEquals(ApiVersionViewModel.FailureReason.HTTP, failed.failureReason);
        assertEquals(429, failed.httpStatusCode);
        assertEquals(baseline, failed.lastVersion);
        assertEquals(checkedAt, failed.lastCheckedAt);
    }

    @Test public void reportsTimeoutWithoutExposingExceptionText() throws Exception {
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            throw new SocketTimeoutException("sensitive transport detail");
        }).build();
        model = new ApiVersionViewModel(application, new ApiVersionCheck(client));
        await(() -> model.state().getValue().status == ApiVersionViewModel.Status.NOT_CHECKED);

        model.checkNow();
        await(() -> model.state().getValue().status == ApiVersionViewModel.Status.FAILED);

        ApiVersionViewModel.State failed = model.state().getValue();
        assertEquals(ApiVersionViewModel.FailureReason.TIMEOUT, failed.failureReason);
        assertEquals(0, failed.httpStatusCode);
    }

    @Test public void cancelRestoresPreviousStateAndDoesNotStoreLateResponse() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            entered.countDown();
            try { release.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(ResponseBody.create(null,
                    "{\"openapi\":\"3.1.0\",\"info\":{\"title\":\"API\",\"version\":\"2.0.0+late\"},\"paths\":{}}"))
                .build();
        }).build();
        model = new ApiVersionViewModel(application, new ApiVersionCheck(client));
        await(() -> model.state().getValue().status == ApiVersionViewModel.Status.NOT_CHECKED);
        model.checkNow();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        model.cancelNow();
        assertEquals(ApiVersionViewModel.Status.NOT_CHECKED, model.state().getValue().status);
        release.countDown();
        Thread.sleep(100);
        shadowOf(Looper.getMainLooper()).idle();
        assertNull(model.state().getValue().lastVersion);
    }
}
