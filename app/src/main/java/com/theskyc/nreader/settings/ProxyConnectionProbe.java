// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLException;

import okhttp3.Authenticator;
import okhttp3.Call;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;

/** Creates an isolated, cancellable request for an unsaved proxy configuration. */
public final class ProxyConnectionProbe {
    public enum Failure { TIMEOUT, DNS, TLS, CONNECT, OTHER }

    private ProxyConnectionProbe() { }

    @NonNull
    public static Failure classifyFailure(@NonNull IOException exception) {
        Throwable cause = exception;
        for (int depth = 0; cause != null && depth < 16; depth++, cause = cause.getCause()) {
            if (cause instanceof InterruptedIOException) return Failure.TIMEOUT;
            if (cause instanceof UnknownHostException) return Failure.DNS;
            if (cause instanceof SSLException) return Failure.TLS;
            if (cause instanceof ConnectException) return Failure.CONNECT;
        }
        return Failure.OTHER;
    }

    @NonNull
    public static Call newCall(@NonNull ProxyConfiguration draft, @NonNull HttpUrl endpoint) {
        return newCall(draft, endpoint, new OkHttpClient.Builder());
    }

    @NonNull
    static Call newCall(@NonNull ProxyConfiguration draft, @NonNull HttpUrl endpoint,
                        @NonNull OkHttpClient.Builder builder) {
        if (!endpoint.isHttps() || !endpoint.username().isEmpty() || !endpoint.password().isEmpty()
            || endpoint.fragment() != null) {
            throw new IllegalArgumentException("Invalid proxy test endpoint");
        }
        OkHttpClient client = draft.applyTo(builder)
            .cookieJar(CookieJar.NO_COOKIES)
            .authenticator(Authenticator.NONE)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(15, TimeUnit.SECONDS)
            .build();
        return client.newCall(new Request.Builder().url(endpoint).get().build());
    }
}
