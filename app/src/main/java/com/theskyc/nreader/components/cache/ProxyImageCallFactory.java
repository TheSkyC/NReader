// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.cache;

import androidx.annotation.NonNull;

import com.theskyc.nreader.settings.ProxyConfiguration;

import java.util.function.Supplier;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;

final class ProxyImageCallFactory implements Call.Factory {
    private final Supplier<ProxyConfiguration> configurations;
    private ProxyConfiguration configuration;
    private OkHttpClient client;

    ProxyImageCallFactory(Supplier<ProxyConfiguration> configurations) {
        this.configurations = configurations;
    }

    @NonNull
    @Override
    public Call newCall(@NonNull Request request) {
        return clientFor(configurations.get()).newCall(request);
    }

    synchronized OkHttpClient clientFor(ProxyConfiguration current) {
        if (current != configuration) {
            client = current.applyTo(new OkHttpClient.Builder())
                .addNetworkInterceptor(new ReaderPrefetchByteLimitInterceptor())
                .build();
            configuration = current;
        }
        return client;
    }
}
