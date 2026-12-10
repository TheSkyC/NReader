// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.source.PageReference;
import com.theskyc.nreader.api.source.jm.JmChapterAccessPlan;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.files.DownloadIntegrity;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

/** Acquires JM pages into a verified, source-qualified reader cache. */
public final class JmComicReaderPageAcquirer implements ReaderPageAcquirer {
    private static final Object CACHE_LOCK = new Object();
    private static final long MAX_PAGE_BYTES = 50L * 1024 * 1024;
    private static final String PROCESSING_VERSION = "jm-page-v1";

    private final JmComicSource source;
    private final JmChapterAccessPlan accessPlan;
    private final File cacheDirectory;

    public JmComicReaderPageAcquirer(@NonNull JmComicSource source,
                                     @NonNull JmChapterAccessPlan accessPlan,
                                     @NonNull File cacheDirectory) {
        this.source = Objects.requireNonNull(source, "source");
        this.accessPlan = Objects.requireNonNull(accessPlan, "accessPlan");
        this.cacheDirectory = Objects.requireNonNull(cacheDirectory, "cacheDirectory");
    }

    @NonNull
    @Override
    @WorkerThread
    public ReaderPage acquire(@NonNull PageReference page, @NonNull CancellationSignal cancellationSignal)
        throws IOException {
        Objects.requireNonNull(page, "page");
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        if (!accessPlan.manifest().pages().pages().contains(page)) {
            throw new IOException("Page is outside the pinned JM manifest");
        }
        if (cancellationSignal.isCanceled()) throw new IOException("JM page acquisition was cancelled");

        File destination = pageFile(page);
        synchronized (CACHE_LOCK) {
            if (cancellationSignal.isCanceled()) throw new IOException("JM page acquisition was cancelled");
            if (DownloadIntegrity.isReadablePage(destination)) return ReaderPage.local(destination);
            if (destination.exists() && !destination.delete()) {
                throw new IOException("Unable to remove a damaged JM reader cache entry");
            }
            source.downloadPage(accessPlan, Math.toIntExact(page.ordinal()), destination.toPath(),
                MAX_PAGE_BYTES, cancellationSignal);
            if (cancellationSignal.isCanceled()) throw new IOException("JM page acquisition was cancelled");
            if (!DownloadIntegrity.isReadablePage(destination)) {
                Files.deleteIfExists(destination.toPath());
                throw new IOException("JM page did not produce a readable image");
            }
            return ReaderPage.local(destination);
        }
    }

    File pageFile(@NonNull PageReference page) throws IOException {
        String identity = accessPlan.manifest().unitKey().workKey().sourceId().value() + "\n"
            + accessPlan.manifest().unitKey().workKey().nativeId() + "\n"
            + accessPlan.manifest().unitKey().nativeId() + "\n"
            + Objects.requireNonNull(page.stableId(), "JM pages require stable native names") + "\n"
            + PROCESSING_VERSION;
        return new File(cacheDirectory, digest(identity) + ".page");
    }

    private static String digest(String value) throws IOException {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte item : bytes) result.append(String.format(java.util.Locale.ROOT, "%02x", item & 0xff));
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException("SHA-256 is unavailable", impossible);
        }
    }
}
