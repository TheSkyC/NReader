package com.theskyc.nreader.async.downloader;

import android.content.Context;
import android.os.CancellationSignal;

import com.theskyc.nreader.api.source.PageReference;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.jm.JmChapterAccessPlan;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.AccountRuntime;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** In-memory page acquisition for one download attempt. */
final class SourceDownloadPlan {
    private interface PageDownload {
        void download(int ordinal, Path destination, long byteLimit, CancellationSignal signal) throws IOException;
    }

    private final SourcePageManifest manifest;
    private final PageDownload pages;
    private final String fingerprint;

    private SourceDownloadPlan(SourcePageManifest manifest, PageDownload pages, String fingerprint) {
        this.manifest = manifest;
        this.pages = pages;
        this.fingerprint = fingerprint;
    }

    static boolean supports(UnitKey unit) {
        return SourceId.JMCOMIC.equals(unit.workKey().sourceId()) && !unit.isDefaultUnit();
    }

    static SourceDownloadPlan resolve(Context context, UnitKey unit, CancellationSignal signal) throws IOException {
        if (!supports(unit)) throw new IOException("Source does not support this reading unit");
        JmComicSource source = JmComicSource.create(Global.getClient(context), AccountRuntime.activeJmSession());
        JmChapterAccessPlan accessPlan = source.pagePlan(unit.workKey().nativeId(), unit.nativeId(), signal);
        SourcePageManifest manifest = accessPlan.manifest().pages();
        return new SourceDownloadPlan(manifest,
            (ordinal, destination, limit, cancellation) -> source.downloadPage(accessPlan, ordinal,
                destination, limit, cancellation), fingerprint(accessPlan));
    }

    SourcePageManifest manifest() {
        return manifest;
    }

    String fingerprint() {
        return fingerprint;
    }

    void download(int ordinal, Path destination, long byteLimit, CancellationSignal signal) throws IOException {
        pages.download(ordinal, destination, byteLimit, signal);
    }

    private static String fingerprint(JmChapterAccessPlan accessPlan) throws IOException {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream output = new DataOutputStream(bytes)) {
                SourcePageManifest manifest = accessPlan.manifest().pages();
                UnitKey unit = manifest.unitKey();
                output.writeUTF("jm-image-v1");
                output.writeUTF(unit.workKey().sourceId().value());
                output.writeUTF(unit.workKey().nativeId());
                output.writeBoolean(unit.isDefaultUnit());
                if (!unit.isDefaultUnit()) output.writeUTF(unit.nativeId());
                output.writeInt(accessPlan.scrambleId());
                output.writeInt(manifest.pages().size());
                for (PageReference page : manifest.pages()) {
                    if (page.stableId() == null) throw new IOException("JM page identity is unavailable");
                    output.writeUTF(page.stableId());
                }
            }
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());
            char[] hex = "0123456789abcdef".toCharArray();
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                result.append(hex[(value >>> 4) & 0x0f]);
                result.append(hex[value & 0x0f]);
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
