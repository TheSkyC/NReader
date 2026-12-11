package com.theskyc.nreader.async.downloader;

import android.content.Context;
import android.os.CancellationSignal;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.jm.JmChapterAccessPlan;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.settings.Global;

import java.io.IOException;
import java.nio.file.Path;

/** In-memory page acquisition for one download attempt. */
final class SourceDownloadPlan {
    private interface PageDownload {
        void download(int ordinal, Path destination, long byteLimit, CancellationSignal signal) throws IOException;
    }

    private final SourcePageManifest manifest;
    private final PageDownload pages;

    private SourceDownloadPlan(SourcePageManifest manifest, PageDownload pages) {
        this.manifest = manifest;
        this.pages = pages;
    }

    static boolean supports(UnitKey unit) {
        return SourceId.JMCOMIC.equals(unit.workKey().sourceId()) && !unit.isDefaultUnit();
    }

    static SourceDownloadPlan resolve(Context context, UnitKey unit, CancellationSignal signal) throws IOException {
        if (!supports(unit)) throw new IOException("Source does not support this reading unit");
        JmComicSource source = JmComicSource.create(Global.getClient(context));
        JmChapterAccessPlan plan = source.pagePlan(unit.workKey().nativeId(), unit.nativeId(), signal);
        return new SourceDownloadPlan(plan.manifest().pages(),
            (ordinal, destination, limit, cancellation) ->
                source.downloadPage(plan, ordinal, destination, limit, cancellation));
    }

    SourcePageManifest manifest() {
        return manifest;
    }

    void download(int ordinal, Path destination, long byteLimit, CancellationSignal signal) throws IOException {
        pages.download(ordinal, destination, byteLimit, signal);
    }
}
