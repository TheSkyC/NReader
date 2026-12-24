// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.views;

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.AttributeSet;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;

import com.theskyc.nreader.R;
import com.theskyc.nreader.components.CookieInterceptor;

public class CFTokenView {

    private final ViewGroup masterLayout;
    private final CFTokenWebView webView;
    private volatile boolean destroyed;

    public CFTokenView(ViewGroup masterLayout) {
        this.masterLayout = masterLayout;
        webView=masterLayout.findViewById(R.id.webView);
        MaterialButton button = masterLayout.findViewById(R.id.hideWebView);
        button.setOnClickListener(v -> CookieInterceptor.hideWebView());
    }

    public CFTokenWebView getWebView() {
        return webView;
    }

    public void setVisibility(int visible) {
        if (destroyed) return;
        masterLayout.setVisibility(visible);
    }

    public boolean isDestroyed() {
        return destroyed;
    }

    public void destroy() {
        if (destroyed) return;
        destroyed = true;
        webView.stopLoading();
        if (webView.getParent() instanceof ViewGroup)
            ((ViewGroup) webView.getParent()).removeView(webView);
        webView.destroy();
    }

    public void post(Runnable o) {
        masterLayout.post(o);
    }


    public static class CFTokenWebView extends WebView{
        public CFTokenWebView(@NonNull Context context) {
            super(context);
            init();
        }

        public CFTokenWebView(@NonNull Context context, @Nullable @org.jetbrains.annotations.Nullable AttributeSet attrs) {
            super(context, attrs);
            init();
        }

        public CFTokenWebView(@NonNull Context context, @Nullable @org.jetbrains.annotations.Nullable AttributeSet attrs, int defStyleAttr) {
            super(context, attrs, defStyleAttr);
            init();
        }

        private void init() {
            forceAcceptCookies();
            applyWebViewSettings();
        }

        private void forceAcceptCookies() {
            CookieManager.getInstance().setAcceptCookie(true);
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true);
        }

        @SuppressLint("SetJavaScriptEnabled")
        private void applyWebViewSettings() {
            setWebChromeClient(new WebChromeClient());
            setWebViewClient(new WebViewClient());
            WebSettings webSettings = getSettings();
            webSettings.setJavaScriptEnabled(true);
            webSettings.setDomStorageEnabled(true);
            webSettings.setUseWideViewPort(true);
            webSettings.setLoadWithOverviewMode(true);
            webSettings.setCacheMode(WebSettings.LOAD_DEFAULT);
            webSettings.setSupportZoom(true);
            webSettings.setBuiltInZoomControls(true);
            webSettings.setDisplayZoomControls(false);
            webSettings.setAllowContentAccess(true);
        }

    }

}
