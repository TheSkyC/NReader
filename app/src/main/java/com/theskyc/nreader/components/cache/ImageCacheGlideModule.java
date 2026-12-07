package com.theskyc.nreader.components.cache;

import android.content.Context;

import androidx.annotation.NonNull;

import com.bumptech.glide.GlideBuilder;
import com.bumptech.glide.Glide;
import com.bumptech.glide.annotation.GlideModule;
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.integration.okhttp3.OkHttpUrlLoader;
import com.bumptech.glide.module.AppGlideModule;
import com.bumptech.glide.Registry;
import com.theskyc.nreader.settings.Global;

import java.io.InputStream;

import okhttp3.Call;

@GlideModule
public final class ImageCacheGlideModule extends AppGlideModule {
    @Override
    public void applyOptions(@NonNull Context context, @NonNull GlideBuilder builder) {
        builder.setDiskCache(new InternalCacheDiskCacheFactory(context, ImageCacheQuota.configuredBytes(context)));
    }

    @Override
    public void registerComponents(@NonNull Context context, @NonNull Glide glide, @NonNull Registry registry) {
        Context appContext = context.getApplicationContext();
        Call.Factory factory = new ProxyImageCallFactory(() -> Global.getProxyConfiguration(appContext));
        registry.replace(GlideUrl.class, InputStream.class, new OkHttpUrlLoader.Factory(factory));
    }
}
