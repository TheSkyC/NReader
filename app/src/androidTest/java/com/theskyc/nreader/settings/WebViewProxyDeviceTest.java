// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.security.NetworkSecurityPolicy;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.webkit.WebViewFeature;

import com.theskyc.nreader.AccountLoginActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.components.views.TurnstileDialog;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class WebViewProxyDeviceTest {
    private static final int SYSTEM_PROXY_OBSERVATION_PORT = 18766;

    @Test public void authenticatedProxyShowsBlockedVerificationWithoutLoading() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        Activity activity = instrumentation.startActivitySync(new Intent(context, AccountLoginActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Dialog> dialog = new AtomicReference<>();
        CountDownLatch blocked = new CountDownLatch(1);
        AtomicInteger cancelled = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();
        try (ServerSocket proxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            proxy.setSoTimeout(2000);
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "test-user", "test-pass", 0L));
            instrumentation.runOnMainSync(() -> dialog.set(TurnstileDialog.show(activity, "test-site-key",
                new TurnstileDialog.Callback() {
                    @Override public void onToken(String token, String userAgent, String cookies) { }
                    @Override public void onCancelled() { cancelled.incrementAndGet(); }
                    @Override public void onFailure() { failures.incrementAndGet(); blocked.countDown(); }
                })));
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                TextView message = dialog.get().findViewById(android.R.id.message);
                assertTrue(dialog.get().isShowing());
                assertEquals(context.getString(R.string.proxy_webview_blocked), message.getText().toString());
                assertEquals(0, failures.get());
                dialog.get().dismiss();
            });
            assertTrue("Dismissed verification did not report its failure", blocked.await(10, TimeUnit.SECONDS));
            assertEquals(1, failures.get());
            assertEquals(0, cancelled.get());
            assertThrows(SocketTimeoutException.class, proxy::accept);
        } finally {
            instrumentation.runOnMainSync(() -> {
                if (dialog.get() != null) dialog.get().dismiss();
                activity.finish();
            });
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void dismissedVerificationDoesNotLoadAfterDelayedProxyOverride() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        Activity activity = instrumentation.startActivitySync(new Intent(context, AccountLoginActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Runnable> delayed = new AtomicReference<>();
        CountDownLatch captured = new CountDownLatch(1);
        CountDownLatch drained = new CountDownLatch(1);
        AtomicInteger cancelled = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        AtomicInteger tokens = new AtomicInteger();
        Handler main = new Handler(Looper.getMainLooper());
        try (ServerSocket proxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            proxy.setSoTimeout(2000);
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            WebViewProxyCoordinator.apply(context, ignored -> { }, command -> {
                delayed.set(command);
                captured.countDown();
            });
            assertTrue("Initial proxy override did not complete", captured.await(10, TimeUnit.SECONDS));
            instrumentation.runOnMainSync(() -> {
                Dialog dialog = TurnstileDialog.show(activity, "test-site-key", new TurnstileDialog.Callback() {
                    @Override public void onToken(String token, String userAgent, String cookies) { tokens.incrementAndGet(); }
                    @Override public void onCancelled() { cancelled.incrementAndGet(); }
                    @Override public void onFailure() { failed.incrementAndGet(); }
                });
                dialog.dismiss();
            });
            WebViewProxyCoordinator.apply(context, ignored -> drained.countDown());
            main.post(delayed.getAndSet(null));
            assertTrue("Queued proxy overrides did not complete", drained.await(15, TimeUnit.SECONDS));
            assertEquals(1, cancelled.get());
            assertEquals(0, failed.get());
            assertEquals(0, tokens.get());
            assertThrows(SocketTimeoutException.class, proxy::accept);
        } finally {
            Runnable pending = delayed.getAndSet(null);
            if (pending != null) main.post(pending);
            instrumentation.runOnMainSync(activity::finish);
            Global.saveProxyConfiguration(context, previous);
        }
    }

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

    @Test public void webViewSwitchesFromDirectToProxyWithoutDirectFallback() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE));
        assumeTrue(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("127.0.0.1"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        AtomicReference<WebView> view = new AtomicReference<>();
        CountDownLatch directLoaded = new CountDownLatch(1);
        ExecutorService server = Executors.newSingleThreadExecutor();
        try (ServerSocket origin = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             ServerSocket proxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            origin.setSoTimeout(5000);
            proxy.setSoTimeout(5000);
            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            instrumentation.runOnMainSync(() -> {
                WebView webView = new WebView(context);
                view.set(webView);
                webView.setWebViewClient(new WebViewClient() {
                    @Override public void onPageFinished(WebView webView, String url) {
                        if (url.endsWith("/direct")) directLoaded.countDown();
                    }
                });
                WebViewProxyCoordinator.apply(context, applied -> {
                    if (applied) webView.loadUrl("http://127.0.0.1:" + origin.getLocalPort() + "/direct");
                });
            });

            java.util.concurrent.Future<String> directRequest = server.submit(() -> {
                try (Socket socket = origin.accept()) {
                    socket.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(
                        socket.getInputStream(), StandardCharsets.US_ASCII));
                    String request = input.readLine();
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) { }
                    byte[] body = "<html><body>direct</body></html>".getBytes(StandardCharsets.US_ASCII);
                    socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + body.length
                        + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().write(body);
                    return request;
                }
            });
            assertTrue("Direct WebView page did not load", directLoaded.await(10, TimeUnit.SECONDS));
            assertTrue(directRequest.get(5, TimeUnit.SECONDS).startsWith("GET /direct "));
            origin.setSoTimeout(1000);
            try (Socket favicon = origin.accept()) {
                favicon.setSoTimeout(2000);
                BufferedReader input = new BufferedReader(new InputStreamReader(
                    favicon.getInputStream(), StandardCharsets.US_ASCII));
                String request = input.readLine();
                String line;
                while ((line = input.readLine()) != null && !line.isEmpty()) { }
                assertTrue("Unexpected request from the previous direct page", request.startsWith("GET /favicon.ico "));
                favicon.getOutputStream().write(("HTTP/1.1 204 No Content\r\n"
                    + "Content-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            } catch (SocketTimeoutException ignored) { }
            origin.setSoTimeout(5000);

            CountDownLatch proxyApplied = new CountDownLatch(1);
            AtomicBoolean applied = new AtomicBoolean();
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0L));
            java.util.concurrent.Future<String> unexpectedOriginRequest = server.submit(() -> {
                try (Socket connection = origin.accept()) {
                    connection.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(
                        connection.getInputStream(), StandardCharsets.US_ASCII));
                    return input.readLine();
                }
            });
            instrumentation.runOnMainSync(() -> WebViewProxyCoordinator.apply(context, success -> {
                applied.set(success);
                if (success) view.get().loadUrl("http://127.0.0.1:" + origin.getLocalPort() + "/proxied");
                proxyApplied.countDown();
            }));
            assertTrue("HTTP proxy override did not complete", proxyApplied.await(10, TimeUnit.SECONDS));
            assertTrue("HTTP proxy override was not applied", applied.get());
            try (Socket connection = proxy.accept()) {
                connection.setSoTimeout(5000);
                BufferedReader input = new BufferedReader(new InputStreamReader(
                    connection.getInputStream(), StandardCharsets.US_ASCII));
                assertTrue("WebView request did not reach the proxy",
                    input.readLine().startsWith("GET http://127.0.0.1:" + origin.getLocalPort() + "/proxied "));
                String line;
                while ((line = input.readLine()) != null && !line.isEmpty()) { }
                connection.getOutputStream().write(("HTTP/1.1 502 Bad Gateway\r\n"
                    + "Content-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            }
            try {
                String directFallback = unexpectedOriginRequest.get(1, TimeUnit.SECONDS);
                throw new AssertionError("WebView contacted the origin after proxy rejection: " + directFallback);
            } catch (TimeoutException expected) { }

            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0L));
            CountDownLatch directApplied = new CountDownLatch(1);
            AtomicBoolean directReady = new AtomicBoolean();
            instrumentation.runOnMainSync(() -> WebViewProxyCoordinator.apply(context, success -> {
                directReady.set(success);
                if (success) view.get().loadUrl("http://127.0.0.1:" + origin.getLocalPort() + "/direct-again");
                directApplied.countDown();
            }));
            assertTrue("Direct WebView route did not complete", directApplied.await(10, TimeUnit.SECONDS));
            assertTrue("Direct WebView route was not applied", directReady.get());
            try (Socket connection = origin.accept()) {
                connection.setSoTimeout(5000);
                BufferedReader input = new BufferedReader(new InputStreamReader(
                    connection.getInputStream(), StandardCharsets.US_ASCII));
                assertTrue("Direct WebView request did not reach the origin",
                    input.readLine().startsWith("GET /direct-again "));
            }
            proxy.setSoTimeout(1000);
            assertThrows(SocketTimeoutException.class, proxy::accept);
        } finally {
            server.shutdownNow();
            if (view.get() != null) instrumentation.runOnMainSync(() -> view.get().destroy());
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void followSystemClearsWebViewOverrideAndUsesAndroidProxy() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE));
        assumeTrue(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("127.0.0.1"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        AtomicReference<WebView> view = new AtomicReference<>();
        CountDownLatch proxiedApplied = new CountDownLatch(1);
        CountDownLatch systemApplied = new CountDownLatch(1);
        try (ServerSocket origin = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             ServerSocket appProxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             ServerSocket systemProxy = new ServerSocket(SYSTEM_PROXY_OBSERVATION_PORT, 1, InetAddress.getByName("127.0.0.1"))) {
            origin.setSoTimeout(1000);
            appProxy.setSoTimeout(5000);
            systemProxy.setSoTimeout(5000);
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("127.0.0.1", appProxy.getLocalPort(), null, null, 0L));
            instrumentation.runOnMainSync(() -> {
                WebView webView = new WebView(context);
                view.set(webView);
                WebViewProxyCoordinator.apply(context, success -> {
                    if (success) webView.loadUrl("http://127.0.0.1:" + origin.getLocalPort() + "/app-proxy");
                    proxiedApplied.countDown();
                });
            });
            assertTrue("Application proxy override did not complete", proxiedApplied.await(10, TimeUnit.SECONDS));
            try (Socket socket = appProxy.accept()) {
                socket.setSoTimeout(5000);
                BufferedReader input = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.US_ASCII));
                assertTrue(input.readLine().startsWith("GET http://127.0.0.1:" + origin.getLocalPort() + "/app-proxy "));
                readHeaders(input);
                socket.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
            }

            Global.saveProxyConfiguration(context, ProxyConfiguration.followSystem(0L));
            AtomicBoolean restored = new AtomicBoolean();
            instrumentation.runOnMainSync(() -> WebViewProxyCoordinator.apply(context, success -> {
                restored.set(success);
                if (success) view.get().loadUrl("https://webview-system-proxy-observation.invalid/system-proxy");
                systemApplied.countDown();
            }));
            assertTrue("System route application did not complete", systemApplied.await(10, TimeUnit.SECONDS));
            assertTrue("WebView system route was not restored", restored.get());
            boolean targetReached = false;
            while (!targetReached) {
                try (Socket socket = systemProxy.accept()) {
                    socket.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(
                        socket.getInputStream(), StandardCharsets.US_ASCII));
                    String request = input.readLine();
                    targetReached = request.startsWith("CONNECT webview-system-proxy-observation.invalid:443 ");
                    readHeaders(input);
                    socket.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                }
            }
            assertThrows(SocketTimeoutException.class, origin::accept);
        } finally {
            if (view.get() != null) instrumentation.runOnMainSync(() -> view.get().destroy());
            Global.saveProxyConfiguration(context, previous);
        }
    }

    private static void readHeaders(BufferedReader input) throws Exception {
        String line;
        while ((line = input.readLine()) != null && !line.isEmpty()) { }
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
