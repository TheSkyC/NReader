// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.webkit.WebViewFeature;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class WebViewProxyDeviceTest {
    @Test public void webViewUsesHttpProxyForHttpsConnection() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        AtomicReference<WebView> view = new AtomicReference<>();
        try (ServerSocket proxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            proxy.setSoTimeout(15000);
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            CountDownLatch applied = new CountDownLatch(1);
            AtomicBoolean ready = new AtomicBoolean();
            instrumentation.runOnMainSync(() -> {
                WebView webView = new WebView(context);
                view.set(webView);
                WebViewProxyCoordinator.apply(context, success -> {
                    ready.set(success);
                    if (success) webView.loadUrl("https://proxy-test.invalid/");
                    applied.countDown();
                });
            });
            assertTrue("WebView proxy application timed out", applied.await(20, TimeUnit.SECONDS));
            assertTrue("WebView proxy was not applied", ready.get());
            try (Socket connection = proxy.accept()) {
                connection.setSoTimeout(5000);
                BufferedReader request = new BufferedReader(new InputStreamReader(
                    connection.getInputStream(), StandardCharsets.US_ASCII));
                assertTrue("Expected an HTTPS CONNECT through the proxy",
                    request.readLine().startsWith("CONNECT proxy-test.invalid:443 "));
            }
        } finally {
            if (view.get() != null) instrumentation.runOnMainSync(() -> view.get().destroy());
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void authenticatedProxyBlocksWebViewVerification() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        try {
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", 8877, "testuser", "testpass", 0L));
            CountDownLatch applied = new CountDownLatch(1);
            AtomicBoolean ready = new AtomicBoolean(true);
            WebViewProxyCoordinator.apply(context, success -> {
                ready.set(success);
                applied.countDown();
            });
            assertTrue("WebView proxy application timed out", applied.await(20, TimeUnit.SECONDS));
            assertFalse("Authentication must block WebView verification", ready.get());
        } finally {
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void unsupportedWebViewBlocksExplicitRoutes() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        assumeTrue(!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        try {
            Global.saveProxyConfiguration(context, ProxyConfiguration.followSystem(0L));
            assertTrue(apply(context));
            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            assertFalse(apply(context));
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", 8877, null, null, 0L));
            assertFalse(apply(context));
        } finally {
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void unsupportedWebViewRejectsAnOutdatedSystemRoute() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        assumeTrue(!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        CountDownLatch mainBlocked = new CountDownLatch(1);
        CountDownLatch releaseMain = new CountDownLatch(1);
        CountDownLatch completed = new CountDownLatch(1);
        AtomicBoolean ready = new AtomicBoolean(true);
        try {
            Global.saveProxyConfiguration(context, ProxyConfiguration.followSystem(0L));
            new Handler(Looper.getMainLooper()).post(() -> {
                mainBlocked.countDown();
                try {
                    releaseMain.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(mainBlocked.await(5, TimeUnit.SECONDS));
            WebViewProxyCoordinator.apply(context, success -> {
                ready.set(success);
                completed.countDown();
            });
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", 8877, null, null, 0L));
            releaseMain.countDown();
            assertTrue(completed.await(20, TimeUnit.SECONDS));
            assertFalse("An outdated system route must not be released", ready.get());
        } finally {
            releaseMain.countDown();
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void timedOutOverrideBlocksUntilItsLateCallbackArrives() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        AtomicReference<WebView> view = new AtomicReference<>();
        AtomicReference<Runnable> delayedCallback = new AtomicReference<>();
        CountDownLatch callbackCaptured = new CountDownLatch(1);
        CountDownLatch failed = new CountDownLatch(1);
        CountDownLatch queuedCompleted = new CountDownLatch(1);
        AtomicInteger reports = new AtomicInteger();
        AtomicBoolean result = new AtomicBoolean(true);
        AtomicBoolean queuedResult = new AtomicBoolean(true);
        Handler main = new Handler(Looper.getMainLooper());
        try {
            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            instrumentation.runOnMainSync(() -> view.set(new WebView(context)));
            WebViewProxyCoordinator.apply(context, success -> {
                result.set(success);
                reports.incrementAndGet();
                failed.countDown();
            }, command -> {
                delayedCallback.set(command);
                callbackCaptured.countDown();
            });
            assertTrue("WebView did not finish applying the override", callbackCaptured.await(10, TimeUnit.SECONDS));
            WebViewProxyCoordinator.apply(context, success -> {
                queuedResult.set(success);
                queuedCompleted.countDown();
            });
            assertFalse("A queued verification must wait for the pending override",
                queuedCompleted.await(1, TimeUnit.SECONDS));
            assertTrue("The pending override did not time out", failed.await(20, TimeUnit.SECONDS));
            assertFalse(result.get());
            assertTrue(queuedCompleted.await(5, TimeUnit.SECONDS));
            assertFalse("Queued verification must be blocked after timeout", queuedResult.get());
            assertFalse("New verification must be blocked while the callback is pending", apply(context));
            main.post(delayedCallback.getAndSet(null));
            assertTrue("Verification should resume after the late callback", apply(context));
            assertEquals("A timed-out request must only report once", 1, reports.get());
        } finally {
            Runnable pending = delayedCallback.getAndSet(null);
            if (pending != null) main.post(pending);
            if (view.get() != null) instrumentation.runOnMainSync(() -> view.get().destroy());
            Global.saveProxyConfiguration(context, previous);
        }
    }

    private static boolean apply(Context context) throws InterruptedException {
        CountDownLatch completed = new CountDownLatch(1);
        AtomicBoolean result = new AtomicBoolean();
        WebViewProxyCoordinator.apply(context, success -> {
            result.set(success);
            completed.countDown();
        });
        assertTrue("WebView proxy application timed out", completed.await(20, TimeUnit.SECONDS));
        return result.get();
    }
}
