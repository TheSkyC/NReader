// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import androidx.annotation.NonNull;

import okhttp3.HttpUrl;

/** Runtime-only page access facts resolved from a JM chapter template. */
public final class JmChapterAccessPlan {
    private final JmChapterManifest manifest;
    private final HttpUrl imageOrigin;
    private final String cacheSuffix;
    private final int scrambleId;

    JmChapterAccessPlan(@NonNull JmChapterManifest manifest, @NonNull HttpUrl imageOrigin,
                        @NonNull String cacheSuffix, int scrambleId) {
        this.manifest = manifest;
        this.imageOrigin = imageOrigin;
        this.cacheSuffix = cacheSuffix;
        this.scrambleId = scrambleId;
    }

    @NonNull public JmChapterManifest manifest() { return manifest; }
    @NonNull public HttpUrl imageOrigin() { return imageOrigin; }
    @NonNull public String cacheSuffix() { return cacheSuffix; }
    public int scrambleId() { return scrambleId; }
}
