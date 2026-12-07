package com.theskyc.nreader.components;

import android.view.View;
import android.webkit.CookieManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.views.CFTokenView;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;
import com.theskyc.nreader.settings.WebViewProxyCoordinator;

import java.util.HashMap;

public class CookieInterceptor {
    private static volatile boolean intercepting = false;
    private static volatile boolean webViewHidden = false;

    public static void hideWebView() {
        webViewHidden = true;
        CFTokenView tokenView = GeneralActivity.getLastCFView();
        if (tokenView != null) {
            tokenView.post(() -> tokenView.setVisibility(View.GONE));
        }
    }

    @NonNull
    private final Manager manager;
    String cookies = null;
    private CFTokenView web = null;
    private volatile Boolean webViewRouteReady;
    private boolean webViewRouteRequested;

    public CookieInterceptor(@NonNull Manager manager) {
        this.manager = manager;
    }

    private CFTokenView setupWebView() {
        CFTokenView tokenView = GeneralActivity.getLastCFView();
        if (tokenView == null) return null;
        if (!webViewRouteRequested) {
            webViewRouteRequested = true;
            tokenView.post(() -> WebViewProxyCoordinator.apply(tokenView.getWebView().getContext(), applied -> {
                webViewRouteReady = applied;
                if (applied) tokenView.getWebView().loadUrl(Utility.getBaseUrl());
                else LogUtility.w("Cloudflare cookie WebView blocked because its proxy route is unavailable");
            }));
        }
        return tokenView;
    }

    @Nullable
    private CFTokenView getWebView() {
        long deadline = System.currentTimeMillis() + 16000L;
        while (web == null) {
            Utility.threadSleep(100);
            web = setupWebView();
            if (System.currentTimeMillis() >= deadline) return null;
        }
        while (webViewRouteReady == null && System.currentTimeMillis() < deadline) Utility.threadSleep(100);
        if (!Boolean.TRUE.equals(webViewRouteReady)) return null;
        return web;
    }

    private boolean interceptInternal() {
        CFTokenView web = getWebView();
        if (web == null) {
            return false;
        }
        if(!webViewHidden)
            web.post(() -> web.setVisibility(View.VISIBLE));
        CookieManager manager = CookieManager.getInstance();
        HashMap<String, String> cookiesMap = new HashMap<>();
        do {
            Utility.threadSleep(100);
            cookies = manager.getCookie(Utility.getBaseUrl());
            if (cookies == null)
                return true;
            String[] splitCookies = cookies.split("; ");
            for (String splitCookie : splitCookies) {
                String[] kv = splitCookie.split("=", 2);
                if (kv.length == 2) {
                    if (!kv[1].equals(cookiesMap.put(kv[0], kv[1]))) {
                        CookieInterceptor.this.manager.applyCookie(kv[0], kv[1]);
                    }
                }
            }
        } while (!this.manager.endInterceptor());
        web.post(() -> web.setVisibility(View.GONE));
        return true;
    }

    public void intercept() {
        boolean blocked = false;
        while(!manager.endInterceptor()){
            while (intercepting) {
                Utility.threadSleep(100);
            }
            intercepting = true;
            synchronized (CookieInterceptor.class) {
                if (!manager.endInterceptor()) {
                    blocked = !interceptInternal();
                }
            }
            intercepting = false;
            if (blocked) break;
        }
        if (blocked) this.manager.onBlocked();
        else this.manager.onFinish();
    }

    public interface Manager {
        void applyCookie(String key, String value);

        boolean endInterceptor();

        void onFinish();

        default void onBlocked() { onFinish(); }
    }
}
