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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Stores one immutable edition per device-local task. */
@WorkerThread
public final class SourceDownloadFiles {
    public static final int MAX_PAGES = 5000;
    private static final int FORMAT = 1;
    private static final int CHECKPOINT_FORMAT = 1;
    private static final long MAX_CHECKPOINT_BYTES = 8L * 1024 * 1024;
    private static final String MANIFEST = "manifest.bin";
    private static final String CHECKPOINT = "checkpoint.bin";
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

    public Path prepareStaging(String claimId, SourcePageManifest manifest, String fingerprint) throws IOException {
        if (!unitKey.equals(manifest.unitKey()) || manifest.coverage() != SourcePageManifest.Coverage.COMPLETE
            || manifest.pages().size() > MAX_PAGES || !fingerprint.matches("[0-9a-f]{64}")
            || !hasStablePageIds(manifest))
            throw new IOException("Cannot checkpoint an unverified page plan");
        if (claimId == null || !claimId.matches("[0-9a-f]{32}"))
            throw new IOException("Invalid source download claim");
        Files.createDirectories(directory.getParent());
        Path staging = directory.getParent().resolve(directory.getFileName() + ".part-" + claimId);
        if (Files.exists(staging, LinkOption.NOFOLLOW_LINKS)) {
            if (readCheckpoint(staging, manifest, fingerprint)) return staging;
            deleteTree(staging);
        }
        Files.createDirectory(staging);
        writeCheckpoint(staging, manifest, fingerprint);
        return staging;
    }

    public int verifiedPagePrefix(Path staging, SourcePageManifest manifest, String fingerprint) {
        if (!readCheckpoint(staging, manifest, fingerprint)) return 0;
        return verifiedPagePrefix(staging, manifest);
    }

    @Nullable
    public Checkpoint findReusableCheckpoint(Path currentStaging, SourcePageManifest manifest,
                                             String fingerprint) throws IOException {
        Checkpoint best = null;
        String prefix = directory.getFileName() + ".part-";
        try (java.nio.file.DirectoryStream<Path> entries = Files.newDirectoryStream(directory.getParent())) {
            for (Path entry : entries) {
                if (!Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)
                    || entry.equals(currentStaging) || !entry.getFileName().toString().startsWith(prefix)
                    || !readCheckpoint(entry, manifest, fingerprint)) continue;
                int pageCount = verifiedPagePrefix(entry, manifest);
                if (pageCount > 0 && (best == null || pageCount > best.completedPages))
                    best = new Checkpoint(entry, pageCount);
            }
        }
        return best;
    }

    private boolean readCheckpoint(Path staging, SourcePageManifest manifest, String fingerprint) {
        if (staging == null || fingerprint == null || !fingerprint.matches("[0-9a-f]{64}")
            || !Files.isDirectory(staging, LinkOption.NOFOLLOW_LINKS)) return false;
        Path marker = staging.resolve(CHECKPOINT);
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) return false;
        try {
            if (Files.size(marker) > MAX_CHECKPOINT_BYTES) return false;
            try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(marker)))) {
                if (input.readInt() != CHECKPOINT_FORMAT
                    || !unitKey.workKey().sourceId().value().equals(input.readUTF())
                    || !unitKey.workKey().nativeId().equals(input.readUTF())
                    || unitKey.isDefaultUnit() != input.readBoolean()
                    || (!unitKey.isDefaultUnit() && !unitKey.nativeId().equals(input.readUTF()))
                    || !fingerprint.equals(input.readUTF())) return false;
                int count = input.readInt();
                if (count != manifest.pages().size()) return false;
                for (PageReference page : manifest.pages()) {
                    if (page.stableId() == null || !page.stableId().equals(input.readUTF())) return false;
                }
                return input.read() == -1;
            }
        } catch (IOException | RuntimeException invalidCheckpoint) {
            return false;
        }
    }

    private void writeCheckpoint(Path staging, SourcePageManifest manifest, String fingerprint) throws IOException {
        try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
            Files.newOutputStream(staging.resolve(CHECKPOINT))))) {
            output.writeInt(CHECKPOINT_FORMAT);
            output.writeUTF(unitKey.workKey().sourceId().value());
            output.writeUTF(unitKey.workKey().nativeId());
            output.writeBoolean(unitKey.isDefaultUnit());
            if (!unitKey.isDefaultUnit()) output.writeUTF(unitKey.nativeId());
            output.writeUTF(fingerprint);
            output.writeInt(manifest.pages().size());
            for (PageReference page : manifest.pages()) output.writeUTF(page.stableId());
        }
    }

    private static int verifiedPagePrefix(Path staging, SourcePageManifest manifest) {
        int prefix = 0;
        for (PageReference page : manifest.pages()) {
            Path path = pagePath(staging, page.ordinal());
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                || !DownloadIntegrity.isVerifiedPage(path.toFile())) break;
            prefix++;
        }
        return prefix;
    }

    private static boolean hasStablePageIds(SourcePageManifest manifest) {
        for (PageReference page : manifest.pages()) {
            if (page.stableId() == null) return false;
        }
        return true;
    }

    public static final class Checkpoint {
        public final Path directory;
        public final int completedPages;

        private Checkpoint(Path directory, int completedPages) {
            this.directory = directory;
            this.completedPages = completedPages;
        }
    }

    public static Path pagePath(Path directory, long ordinal) {
        return directory.resolve(ordinal + ".page");
    }

    public static Path incomingPagePath(Path directory, long ordinal) {
        return directory.resolve(ordinal + ".incoming");
    }

    public static void publishVerifiedPage(Path staging, long ordinal) throws IOException {
        Path incoming = incomingPagePath(staging, ordinal);
        if (!Files.isRegularFile(incoming, LinkOption.NOFOLLOW_LINKS)
            || !DownloadIntegrity.isVerifiedPage(incoming.toFile()))
            throw new IOException("Cannot publish an unverified source page");
        Files.move(incoming, pagePath(staging, ordinal), StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING);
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
        String attemptPrefix = directory.getFileName() + ".part-";
        if (Files.isDirectory(directory.getParent(), LinkOption.NOFOLLOW_LINKS)) {
            try (java.nio.file.DirectoryStream<Path> entries = Files.newDirectoryStream(directory.getParent())) {
                for (Path entry : entries) {
                    if (entry.getFileName().toString().startsWith(attemptPrefix)) deleteTree(entry);
                }
            }
        }
    }

    public static void recoverInterruptedFiles(Context context) throws IOException {
        recoverInterruptedFiles(context, java.util.Collections.emptySet());
    }

    public static void recoverInterruptedFiles(Context context, Set<String> retainedTaskIds) throws IOException {
        Path root = context.getFilesDir().toPath().resolve("source-downloads");
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return;
        Set<String> safeTaskIds = retainedTaskIds == null ? java.util.Collections.emptySet()
            : new HashSet<>(retainedTaskIds);
        try (java.nio.file.DirectoryStream<Path> sources = Files.newDirectoryStream(root)) {
            for (Path source : sources) {
                if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) continue;
                try (java.nio.file.DirectoryStream<Path> entries = Files.newDirectoryStream(source)) {
                    for (Path entry : entries) {
                        String name = entry.getFileName().toString();
                        if (name.contains(".part-")) {
                            int attemptMarker = name.indexOf(".part-");
                            String taskId = attemptMarker < 1 ? "" : name.substring(0, attemptMarker);
                            String claimId = attemptMarker < 1 ? "" : name.substring(attemptMarker + 6);
                            Path checkpoint = entry.resolve(CHECKPOINT);
                            if (!safeTaskIds.contains(taskId) || !taskId.matches("[0-9a-f]{32}")
                                || !Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)
                                || !claimId.matches("[0-9a-f]{32}")
                                || !Files.isRegularFile(checkpoint, LinkOption.NOFOLLOW_LINKS)
                                || Files.size(checkpoint) > MAX_CHECKPOINT_BYTES) deleteTree(entry);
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
