package com.theskyc.nreader.files;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.source.PageReference;
import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.async.database.SourceDownloadTask;
import com.theskyc.nreader.components.reader.ReaderPage;
import com.theskyc.nreader.components.reader.ReaderSession;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;

/** Stores one immutable edition per device-local task. */
@WorkerThread
public final class SourceDownloadFiles {
    public static final int MAX_PAGES = 5000;
    private static final int FORMAT = 1;
    private static final String MANIFEST = "manifest.bin";
    private final Path directory;
    private final UnitKey unitKey;

    public SourceDownloadFiles(Context context, SourceDownloadTask task) {
        unitKey = task.unitKey();
        directory = context.getFilesDir().toPath().resolve("source-downloads")
            .resolve(unitKey.workKey().sourceId().value()).resolve(task.taskId());
    }

    public Path prepareStaging() throws IOException {
        Files.createDirectories(directory.getParent());
        return Files.createTempDirectory(directory.getParent(), directory.getFileName() + ".part-");
    }

    public static Path pagePath(Path directory, long ordinal) {
        return directory.resolve(ordinal + ".page");
    }

    public static void discardStaging(Path staging) throws IOException {
        deleteTree(staging);
    }

    private static void deleteTree(Path path) throws IOException {
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            try (java.nio.file.DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
                for (Path child : children) deleteTree(child);
            }
        }
        Files.deleteIfExists(path);
    }

    public void publish(Path staging, SourcePageManifest manifest) throws IOException {
        if (!unitKey.equals(manifest.unitKey()) || manifest.coverage() != SourcePageManifest.Coverage.COMPLETE
            || manifest.pages().isEmpty() || manifest.pages().size() > MAX_PAGES)
            throw new IOException("Cannot store an incomplete or oversized chapter");
        try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
            Files.newOutputStream(staging.resolve(MANIFEST))))) {
            output.writeInt(FORMAT);
            output.writeUTF(manifest.unitKey().workKey().sourceId().value());
            output.writeUTF(manifest.unitKey().workKey().nativeId());
            output.writeBoolean(manifest.unitKey().isDefaultUnit());
            if (!manifest.unitKey().isDefaultUnit()) output.writeUTF(manifest.unitKey().nativeId());
            output.writeInt(manifest.pages().size());
            for (PageReference page : manifest.pages()) {
                Path pageFile = pagePath(staging, page.ordinal());
                if (!Files.isRegularFile(pageFile, LinkOption.NOFOLLOW_LINKS) || Files.size(pageFile) == 0)
                    throw new IOException("Cannot publish a missing page");
                output.writeBoolean(page.stableId() != null);
                if (page.stableId() != null) output.writeUTF(page.stableId());
            }
        }
        Path previous = directory.resolveSibling(directory.getFileName() + ".old-" + UUID.randomUUID());
        boolean hadPrevious = Files.exists(directory, LinkOption.NOFOLLOW_LINKS);
        if (hadPrevious) Files.move(directory, previous, StandardCopyOption.ATOMIC_MOVE);
        try {
            Files.move(staging, directory, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException publishFailure) {
            if (hadPrevious && !Files.exists(directory, LinkOption.NOFOLLOW_LINKS))
                Files.move(previous, directory, StandardCopyOption.ATOMIC_MOVE);
            throw publishFailure;
        }
        if (hadPrevious) deleteTree(previous);
    }

    public void deletePublished() throws IOException {
        deleteTree(directory);
    }

    public static void recoverInterruptedFiles(Context context) throws IOException {
        Path root = context.getFilesDir().toPath().resolve("source-downloads");
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return;
        try (java.nio.file.DirectoryStream<Path> sources = Files.newDirectoryStream(root)) {
            for (Path source : sources) {
                if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) continue;
                try (java.nio.file.DirectoryStream<Path> entries = Files.newDirectoryStream(source)) {
                    for (Path entry : entries) {
                        String name = entry.getFileName().toString();
                        if (name.contains(".part-")) {
                            deleteTree(entry);
                        } else {
                            int backupSuffix = name.indexOf(".old-");
                            if (backupSuffix < 1) continue;
                            Path published = source.resolve(name.substring(0, backupSuffix));
                            if (!Files.exists(published, LinkOption.NOFOLLOW_LINKS))
                                Files.move(entry, published, StandardCopyOption.ATOMIC_MOVE);
                            else deleteTree(entry);
                        }
                    }
                }
            }
        }
    }

    @Nullable
    public ReaderSession open(String title) throws IOException {
        SourcePageManifest manifest = readManifest();
        if (manifest == null) return null;
        return new ReaderSession(manifest.unitKey(), title, manifest, (page, cancellation) -> {
            cancellation.throwIfCanceled();
            Path file = pagePath(directory, page.ordinal());
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                || !DownloadIntegrity.isReadablePage(file.toFile())) throw new IOException("Downloaded page is unavailable");
            return ReaderPage.local(file.toFile());
        });
    }

    @Nullable
    public SourcePageManifest readManifest() throws IOException {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return null;
        Path marker = directory.resolve(MANIFEST);
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) return null;
        if (Files.size(marker) > 4L * 1024 * 1024) throw new IOException("Downloaded manifest is too large");
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(marker)))) {
            if (input.readInt() != FORMAT
                || !unitKey.workKey().sourceId().value().equals(input.readUTF())
                || !unitKey.workKey().nativeId().equals(input.readUTF())
                || unitKey.isDefaultUnit() != input.readBoolean()
                || (!unitKey.isDefaultUnit() && !unitKey.nativeId().equals(input.readUTF())))
                throw new IOException("Downloaded manifest identity mismatch");
            int count = input.readInt();
            if (count < 1 || count > MAX_PAGES) throw new IOException("Invalid downloaded page count");
            List<PageReference> pages = new ArrayList<>(count);
            for (int ordinal = 1; ordinal <= count; ordinal++) {
                pages.add(new PageReference(ordinal, input.readBoolean() ? input.readUTF() : null));
                Path page = pagePath(directory, ordinal);
                if (!Files.isRegularFile(page, LinkOption.NOFOLLOW_LINKS)
                    || !DownloadIntegrity.isVerifiedPage(page.toFile()))
                    throw new IOException("Downloaded page is missing");
            }
            if (input.read() != -1) throw new IOException("Unexpected downloaded manifest data");
            return new SourcePageManifest(unitKey, SourcePageManifest.Coverage.COMPLETE, pages);
        } catch (IllegalArgumentException failure) {
            throw new IOException("Invalid downloaded manifest", failure);
        }
    }

}
