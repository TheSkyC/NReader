// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.webkit.WebViewFeature;

import com.theskyc.nreader.AccountLoginActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.components.CookieInterceptor;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.views.CFTokenView;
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
import java.util.Collection;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class VerificationProxyLifecycleTest {
    @Test public void authenticatedProxyBlocksBothVerificationImplementations() throws Exception {
        try (Fixture fixture = new Fixture()) {
            Global.saveProxyConfiguration(fixture.context,
                ProxyConfiguration.http("127.0.0.1", fixture.proxy.getLocalPort(), "test-user", "test-password", 0));
            fixture.startVerification();
            assertTrue("Cookie verification did not reject proxy authentication", fixture.cookieBlocked.await(10, TimeUnit.SECONDS));
            fixture.drain();
            fixture.instrumentation.runOnMainSync(() -> {
                TextView message = fixture.dialog.get().findViewById(android.R.id.message);
                assertEquals(fixture.context.getString(R.string.proxy_webview_blocked), message.getText().toString());
                assertNull(fixture.cookieView.get().getWebView().getUrl());
            });
            assertEquals(0, fixture.connections.get());
            fixture.origin.setSoTimeout(1000);
            org.junit.Assert.assertThrows(SocketTimeoutException.class, fixture.origin::accept);
        }
    }

    @Test public void concurrentVerificationImplementationsUseSelectedProxy() throws Exception {
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE));
        try (Fixture fixture = new Fixture()) {
            fixture.holdOverride();
            fixture.startVerification();
            fixture.awaitQueued(2);
            assertEquals(0, fixture.connections.get());
            fixture.releaseOverride();
            assertTrue("Cookie verification did not reach the proxy", fixture.cookieRequest.await(10, TimeUnit.SECONDS));
            assertTrue("Turnstile script did not reach the proxy", fixture.turnstileRequest.await(10, TimeUnit.SECONDS));
            fixture.origin.setSoTimeout(1000);
            org.junit.Assert.assertThrows(SocketTimeoutException.class, fixture.origin::accept);
        }
    }

    @Test public void concurrentVerificationRejectsStaleProxySnapshot() throws Exception {
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE));
        try (Fixture fixture = new Fixture()) {
            fixture.holdOverride();
            fixture.startVerification();
            fixture.awaitQueued(2);
            Global.saveProxyConfiguration(fixture.context, ProxyConfiguration.direct(0));
            fixture.releaseOverride();
            assertTrue("Cookie verification did not report the stale route", fixture.cookieBlocked.await(10, TimeUnit.SECONDS));
            fixture.drain();
            fixture.instrumentation.runOnMainSync(() -> {
                TextView message = fixture.dialog.get().findViewById(android.R.id.message);
                assertEquals(fixture.context.getString(R.string.proxy_webview_blocked), message.getText().toString());
                assertNull(fixture.cookieView.get().getWebView().getUrl());
            });
            assertEquals(0, fixture.connections.get());
            fixture.origin.setSoTimeout(1000);
            org.junit.Assert.assertThrows(SocketTimeoutException.class, fixture.origin::accept);
        }
    }

    @Test public void destroyedCookieOwnerDoesNotLoadAfterDelayedOverride() throws Exception {
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE));
        try (Fixture fixture = new Fixture()) {
            fixture.holdOverride();
            fixture.startVerification();
            fixture.awaitQueued(2);
            fixture.instrumentation.runOnMainSync(() -> {
                fixture.dialog.get().dismiss();
                fixture.activity.finish();
            });
            long deadline = SystemClock.elapsedRealtime() + 5000;
            while (!fixture.activity.isDestroyed() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25);
            assertTrue("Verification owner did not finish", fixture.activity.isDestroyed());
            fixture.instrumentation.runOnMainSync(() -> {
                assertTrue(fixture.cookieView.get().isDestroyed());
                assertNull(fixture.cookieView.get().getWebView().getParent());
            });
            fixture.releaseOverride();
            assertTrue("Destroyed cookie verification did not stop", fixture.cookieBlocked.await(5, TimeUnit.SECONDS));
            fixture.drain();
            assertFalse("A destroyed owner loaded a verification page", fixture.cookieRequest.await(1, TimeUnit.SECONDS));
            assertEquals(0, fixture.connections.get());
        }
    }

    private static final class Fixture implements AutoCloseable {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final Context context = instrumentation.getTargetContext();
        final ProxyConfiguration previous;
        final SharedPreferences preferences;
        final String mirrorKey;
        final String previousMirror;
        final AccountLoginActivity activity;
        final AtomicReference<CFTokenView> cookieView = new AtomicReference<>();
        final AtomicReference<Dialog> dialog = new AtomicReference<>();
        final AtomicReference<Runnable> delayed = new AtomicReference<>();
        final AtomicInteger connections = new AtomicInteger();
        final CountDownLatch cookieRequest = new CountDownLatch(1);
        final CountDownLatch turnstileRequest = new CountDownLatch(1);
        final CountDownLatch cookieBlocked = new CountDownLatch(1);
        final AtomicBoolean stop = new AtomicBoolean();
        final ExecutorService workers = Executors.newFixedThreadPool(2);
        final ServerSocket proxy;
        final ServerSocket origin;
        final Future<?> observer;
        Future<?> interception;

        Fixture() throws Exception {
            assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
            previous = Global.getProxyConfiguration(context);
            preferences = context.getSharedPreferences("Settings", 0);
            mirrorKey = context.getString(R.string.preference_key_site_mirror);
            previousMirror = preferences.getString(mirrorKey, null);
            proxy = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
            origin = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
            proxy.setSoTimeout(250);
            assertTrue(preferences.edit().putString(mirrorKey, "127.0.0.1:" + origin.getLocalPort()).commit());
            Global.initFromShared(context);
            Global.saveProxyConfiguration(context, ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 0));
            activity = (AccountLoginActivity) instrumentation.startActivitySync(new Intent(context, AccountLoginActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            instrumentation.runOnMainSync(() -> cookieView.set(GeneralActivity.getLastCFView()));
            assertNotNull(cookieView.get());
            observer = workers.submit(() -> {
                while (!stop.get()) {
                    try (Socket socket = proxy.accept()) {
                        connections.incrementAndGet();
                        socket.setSoTimeout(3000);
                        BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                        String request = input.readLine();
                        if (request != null && request.startsWith("CONNECT 127.0.0.1:" + origin.getLocalPort() + " ")) cookieRequest.countDown();
                        if (request != null && request.startsWith("CONNECT challenges.cloudflare.com:443 ")) turnstileRequest.countDown();
                        String line;
                        while ((line = input.readLine()) != null && !line.isEmpty()) { }
                        socket.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    } catch (SocketTimeoutException ignored) {
                    } catch (java.io.IOException exception) {
                        if (!stop.get()) throw new AssertionError(exception);
                    }
                }
            });
        }

        void holdOverride() throws Exception {
            CountDownLatch captured = new CountDownLatch(1);
            WebViewProxyCoordinator.apply(context, ignored -> { }, command -> {
                delayed.set(command);
                captured.countDown();
            });
            assertTrue("Proxy override was not captured", captured.await(10, TimeUnit.SECONDS));
        }

        void startVerification() {
            instrumentation.runOnMainSync(() -> dialog.set(TurnstileDialog.show(activity, "test-site-key", new TurnstileDialog.Callback() {
                @Override public void onToken(String token, String agent, String cookies) { }
                @Override public void onCancelled() { }
                @Override public void onFailure() { }
            })));
            interception = workers.submit(() -> new CookieInterceptor(new CookieInterceptor.Manager() {
                @Override public void applyCookie(String key, String value) { }
                @Override public boolean endInterceptor() { return stop.get(); }
                @Override public void onFinish() { }
                @Override public void onBlocked() { cookieBlocked.countDown(); }
            }).intercept());
        }

        void awaitQueued(int expected) throws Exception {
            java.lang.reflect.Field field = WebViewProxyCoordinator.class.getDeclaredField("QUEUE");
            field.setAccessible(true);
            AtomicInteger size = new AtomicInteger();
            long deadline = SystemClock.elapsedRealtime() + 5000;
            do {
                instrumentation.runOnMainSync(() -> {
                    try {
                        size.set(((Collection<?>) field.get(null)).size());
                    } catch (IllegalAccessException exception) { throw new AssertionError(exception); }
                });
                if (size.get() >= expected) return;
                SystemClock.sleep(25);
            } while (SystemClock.elapsedRealtime() < deadline);
            assertEquals("Verification requests were not queued", expected, size.get());
        }

        void releaseOverride() {
            Runnable pending = delayed.getAndSet(null);
            if (pending != null) new Handler(Looper.getMainLooper()).post(pending);
        }

        void drain() throws Exception {
            CountDownLatch drained = new CountDownLatch(1);
            WebViewProxyCoordinator.apply(context, ignored -> drained.countDown());
            assertTrue("Proxy queue did not drain", drained.await(10, TimeUnit.SECONDS));
            instrumentation.waitForIdleSync();
        }

        @Override public void close() throws Exception {
            stop.set(true);
            releaseOverride();
            instrumentation.runOnMainSync(() -> {
                if (dialog.get() != null) dialog.get().dismiss();
                if (!activity.isDestroyed()) activity.finish();
            });
            try {
                if (interception != null) interception.get(20, TimeUnit.SECONDS);
                observer.get(5, TimeUnit.SECONDS);
            } finally {
                proxy.close();
                origin.close();
                workers.shutdownNow();
                assertTrue(preferences.edit().putString(mirrorKey, previousMirror).commit());
                Global.initFromShared(context);
                Global.saveProxyConfiguration(context, previous);
                drain();
            }
        }
    }
}
