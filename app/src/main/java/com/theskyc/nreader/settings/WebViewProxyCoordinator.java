// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import android.content.Context;
import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebViewFeature;

import com.theskyc.nreader.utility.LogUtility;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Serializes process-wide WebView proxy changes and only releases pages after they complete. */
public final class WebViewProxyCoordinator {
    private static final long APPLY_TIMEOUT_MILLIS = 15000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<Request> QUEUE = new ArrayDeque<>();
    private static final Executor MAIN_EXECUTOR = command -> MAIN.post(command);
    private static boolean applying;
    private static boolean awaitingTimedOutOperation;
    @SuppressLint("StaticFieldLeak")
    @androidx.annotation.Nullable private static Request activeRequest;

    private WebViewProxyCoordinator() { }

    public static void apply(@NonNull Context context, @NonNull Consumer<Boolean> callback) {
        apply(context, callback, MAIN_EXECUTOR);
    }

    @VisibleForTesting
    static void apply(@NonNull Context context, @NonNull Consumer<Boolean> callback,
                      @NonNull Executor callbackExecutor) {
        Context appContext = context.getApplicationContext();
        ProxyConfiguration configuration = Global.getProxyConfiguration(appContext);
        MAIN.post(() -> {
            QUEUE.addLast(new Request(appContext, configuration, callback, callbackExecutor));
            applyNext();
        });
    }

    private static void applyNext() {
        if (applying || QUEUE.isEmpty()) return;
        if (awaitingTimedOutOperation) {
            while (!QUEUE.isEmpty()) report(QUEUE.removeFirst(), false);
            return;
        }
        applying = true;
        Request request = QUEUE.removeFirst();
        activeRequest = request;
        apply(request);
    }

    @SuppressLint("RequiresFeature")
    private static void apply(@NonNull Request request) {
        ProxyConfiguration configuration = request.configuration;
        if (configuration.mode == ProxyConfiguration.Mode.UNAVAILABLE) {
            finish(request, false, true);
            return;
        }
        if (configuration.mode == ProxyConfiguration.Mode.HTTP && configuration.username() != null) {
            LogUtility.w("WebView verification blocked because proxy authentication is unsupported");
            finish(request, false, true);
            return;
        }
        boolean supported = WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE);
        if (!supported) {
            finish(request, configuration.mode == ProxyConfiguration.Mode.FOLLOW_SYSTEM, true);
            return;
        }

        Runnable onApplied = () -> {
            if (!request.operationCompleted.compareAndSet(false, true)) return;
            if (request.timedOut.get()) {
                awaitingTimedOutOperation = false;
                applyNext();
                return;
            }
            if (activeRequest != request) return;
            finish(request, true, true);
        };
        MAIN.postDelayed(() -> {
            if (request.operationCompleted.get() || activeRequest != request) return;
            LogUtility.w("Timed out while applying WebView proxy settings");
            request.timedOut.set(true);
            awaitingTimedOutOperation = true;
            finish(request, false, true);
        }, APPLY_TIMEOUT_MILLIS);

        try {
            ProxyController controller = ProxyController.getInstance();
            switch (configuration.mode) {
                case FOLLOW_SYSTEM:
                    controller.clearProxyOverride(request.callbackExecutor, onApplied);
                    break;
                case DIRECT:
                    controller.setProxyOverride(new ProxyConfig.Builder().addDirect().build(), request.callbackExecutor, onApplied);
                    break;
                case HTTP:
                    String host = configuration.host.indexOf(':') >= 0
                        ? "[" + configuration.host + "]" : configuration.host;
                    ProxyConfig proxy = new ProxyConfig.Builder()
                        .addProxyRule(host + ":" + configuration.port)
                        .removeImplicitRules()
                        .build();
                    controller.setProxyOverride(proxy, request.callbackExecutor, onApplied);
                    break;
                default:
                    finish(request, false, true);
            }
        } catch (RuntimeException exception) {
            request.operationCompleted.set(true);
            LogUtility.w("Unable to apply WebView proxy settings", exception);
            finish(request, false, true);
        }
    }

    private static void report(@NonNull Request request, boolean success) {
        if (request.reported.compareAndSet(false, true)) {
            try {
                request.callback.accept(success);
            } catch (RuntimeException exception) {
                LogUtility.w("WebView proxy completion callback failed", exception);
            }
        }
    }

    private static void finish(@NonNull Request request, boolean success, boolean continueQueue) {
        synchronized (Global.class) {
            // Publish the first page load before a concurrent save can replace this snapshot.
            report(request, success && Global.getProxyConfiguration(request.context) == request.configuration);
        }
        if (continueQueue && activeRequest == request) {
            activeRequest = null;
            applying = false;
            applyNext();
        }
    }

    private static final class Request {
        final Context context;
        final ProxyConfiguration configuration;
        final Consumer<Boolean> callback;
        final Executor callbackExecutor;
        final AtomicBoolean reported = new AtomicBoolean();
        final AtomicBoolean operationCompleted = new AtomicBoolean();
        final AtomicBoolean timedOut = new AtomicBoolean();

        Request(Context context, ProxyConfiguration configuration, Consumer<Boolean> callback, Executor callbackExecutor) {
            this.context = context;
            this.configuration = configuration;
            this.callback = callback;
            this.callbackExecutor = callbackExecutor;
        }
    }
}
