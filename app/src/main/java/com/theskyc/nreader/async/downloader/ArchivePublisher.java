// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.files.GalleryMetadataWriter;
import com.theskyc.nreader.settings.Global;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.ArrayList;
import java.util.Locale;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Publishes verified archive pages into the existing gallery folder contract. */
final class ArchivePublisher {
    private static final byte[] OWNERSHIP_RECORD = {1};
    private static final byte[] OWNERSHIP_WITH_EXISTING_ID = {2};
    private ArchivePublisher() { }

    static File publish(@NonNull Gallery gallery, @NonNull List<File> pages, int galleryId) throws IOException {
        return publish(gallery, pages, galleryId, () -> true);
    }

    static File publish(@NonNull Gallery gallery, @NonNull List<File> pages, int galleryId,
                        @NonNull BooleanSupplier current) throws IOException {
        return publish(gallery, pages, galleryId, current, ignored -> { });
    }

    static File publish(@NonNull Gallery gallery, @NonNull List<File> pages, int galleryId,
                        @NonNull BooleanSupplier current, @NonNull IntConsumer progress) throws IOException {
        return publish(gallery, pages, galleryId, current, progress, null);
    }

    static File publish(@NonNull Gallery gallery, @NonNull List<File> pages, int galleryId,
                        @NonNull BooleanSupplier current, @NonNull IntConsumer progress,
                        String ownershipId) throws IOException {
        if (Global.DOWNLOADFOLDER == null || pages.isEmpty())
            throw storage("Download storage is unavailable", null);
        ensureCurrent(current);
        for (File page : pages) ArchiveImageValidator.validate(page);
        File folder = null;
        boolean folderCreated = false;
        boolean identityMarkerCreated = false;
        boolean ownershipMarkerCreated = false;
        File ownershipMarker = null;
        List<MovedPage> moved = new ArrayList<>();
        try {
            folder = findFolder(Global.DOWNLOADFOLDER, gallery.getPathTitle(), galleryId, ownershipId);
            if (Files.isSymbolicLink(folder.toPath()))
                throw storage("Download folder is unsafe", null);
            if (!folder.isDirectory()) {
                if (!folder.mkdirs() && !folder.isDirectory())
                    throw storage("Unable to create download folder", null);
                folderCreated = true;
            }
            String root = Global.DOWNLOADFOLDER.getCanonicalPath() + File.separator;
            if (!folder.getCanonicalPath().startsWith(root))
                throw storage("Download folder is unsafe", null);
            ownershipMarker = ownershipId == null ? null : new File(folder, ownershipName(ownershipId));
            boolean existingOwnership = ownershipMarker != null && ownershipMarker.isFile();
            preflight(folder, gallery, galleryId, ownershipMarker, existingOwnership);
            if (ownershipMarker != null && !existingOwnership) {
                byte[] record = new File(folder, "." + galleryId).isFile()
                    ? OWNERSHIP_WITH_EXISTING_ID : OWNERSHIP_RECORD;
                Files.write(ownershipMarker.toPath(), record, StandardOpenOption.CREATE_NEW);
                ownershipMarkerCreated = true;
            }
            int published = 0;
            for (File page : pages) {
                ensureCurrent(current);
                File target = new File(folder, page.getName()).getCanonicalFile();
                if (!target.getPath().startsWith(folder.getCanonicalPath() + File.separator))
                    throw storage("Archive page target is unsafe", null);
                if (target.exists()) {
                    if (existingOwnership && isExpectedPage(target, gallery) && sameContent(page, target)) {
                        if (!page.delete()) throw storage("Unable to discard recovered archive page", null);
                        progress.accept(++published);
                        continue;
                    }
                    throw conflict();
                }
                move(page, target);
                moved.add(new MovedPage(page, target));
                progress.accept(++published);
            }
            ensureCurrent(current);
            File idFile = new File(folder, "." + galleryId);
            if (!idFile.exists()) {
                if (!idFile.createNewFile()) throw storage("Unable to write gallery identity", null);
                identityMarkerCreated = true;
            }
            ensureCurrent(current);
            File nomedia = new File(folder, ".nomedia");
            if (!nomedia.exists()) GalleryMetadataWriter.write(folder, gallery);
            return folder;
        } catch (ArchivePublicationException exception) {
            rollback(folder, moved, identityMarkerCreated, ownershipMarkerCreated, galleryId,
                ownershipMarker, folderCreated, exception);
            throw exception;
        } catch (IOException exception) {
            ArchivePublicationException failure = storage(exception.getMessage(), exception);
            rollback(folder, moved, identityMarkerCreated, ownershipMarkerCreated, galleryId,
                ownershipMarker, folderCreated, failure);
            throw failure;
        } catch (RuntimeException exception) {
            ArchivePublicationException failure = storage("Archive publication failed", exception);
            rollback(folder, moved, identityMarkerCreated, ownershipMarkerCreated, galleryId,
                ownershipMarker, folderCreated, failure);
            throw failure;
        }
    }

    private static void ensureCurrent(BooleanSupplier current) throws ArchivePublicationException {
        if (!current.getAsBoolean())
            throw new ArchivePublicationException(ArchivePublicationException.Kind.CANCELED,
                "Archive publish was canceled");
    }

    private static ArchivePublicationException storage(String message, Throwable cause) {
        return cause == null
            ? new ArchivePublicationException(ArchivePublicationException.Kind.STORAGE, message)
            : new ArchivePublicationException(ArchivePublicationException.Kind.STORAGE, message, cause);
    }

    private static void move(File source, File target) throws IOException {
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source.toPath(), target.toPath());
        }
    }

    private static void preflight(File folder, Gallery gallery, int galleryId, File ownershipMarker,
                                  boolean allowExistingPages) throws IOException {
        File[] children = folder.listFiles();
        if (children == null) throw storage("Unable to inspect download folder", null);
        for (File child : children) {
            if (Files.isSymbolicLink(child.toPath())) throw conflict();
            String name = child.getName();
            if (child.isFile() && (name.equals(".nomedia") || name.equals("." + galleryId))) continue;
            if (isOwnershipMarker(name)) {
                if (ownershipMarker != null && child.getCanonicalFile().equals(ownershipMarker.getCanonicalFile())) continue;
                throw conflict();
            }
            if (allowExistingPages && ownershipMarker != null && isExpectedPage(child, gallery)) continue;
            throw conflict();
        }
    }

    private static ArchivePublicationException conflict() {
        return new ArchivePublicationException(ArchivePublicationException.Kind.CONFLICT,
            "Archive publication conflicts with existing gallery content");
    }

    private static boolean sameContent(File first, File second) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return MessageDigest.isEqual(hash(first, digest), hash(second, digest));
        } catch (NoSuchAlgorithmException exception) {
            throw new IOException("Unable to verify archive publication recovery", exception);
        }
    }

    private static byte[] hash(File file, MessageDigest digest) throws IOException {
        digest.reset();
        try (java.io.InputStream input = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[32768];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return digest.digest();
    }

    private static boolean isExpectedPage(File file, Gallery gallery) throws IOException {
        if (!file.isFile()) return false;
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return false;
        int page;
        try {
            page = Integer.parseInt(name.substring(0, dot));
        } catch (NumberFormatException exception) {
            return false;
        }
        if (page < 1 || page > gallery.getPageCount()) return false;
        String expected = gallery.getHighPage(page - 1).getLastPathSegment();
        int expectedDot = expected == null ? -1 : expected.lastIndexOf('.');
        if (expectedDot < 0 || expectedDot == expected.length() - 1
            || !expected.substring(expectedDot + 1).equalsIgnoreCase(name.substring(dot + 1))) return false;
        ArchiveImageValidator.validate(file);
        return true;
    }

    static void discardIncomplete(int galleryId, String ownershipId) throws IOException {
        File root = Global.DOWNLOADFOLDER;
        if (root == null) throw storage("Download storage is unavailable", null);
        String markerName = ownershipName(ownershipId);
        File folder = findOwnedFolder(root, null, markerName);
        if (folder == null) return;
        if (Files.isSymbolicLink(folder.toPath()) || !folder.getCanonicalFile().getParentFile().equals(root.getCanonicalFile()))
            throw storage("Download folder is unsafe", null);
        File marker = new File(folder, markerName);
        File identity = new File(folder, "." + galleryId);
        byte[] record = Files.size(marker.toPath()) == 1 ? Files.readAllBytes(marker.toPath()) : new byte[0];
        boolean hadIdentity = java.util.Arrays.equals(record, OWNERSHIP_WITH_EXISTING_ID);
        boolean createdIdentity = java.util.Arrays.equals(record, OWNERSHIP_RECORD);
        if ((!hadIdentity && !createdIdentity) || (createdIdentity && identity.isFile())) {
            // Legacy markers were written before preflight, so they do not prove page ownership.
            Files.deleteIfExists(marker.toPath());
            return;
        }
        List<File> published = new ArrayList<>();
        try (var children = Files.newDirectoryStream(folder.toPath())) {
            for (var child : children) {
                if (child.getFileName().toString().matches("[1-9][0-9]{0,5}\\.(png|jpg|jpeg|gif|webp)")
                    && Files.isRegularFile(child, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    published.add(child.toFile());
            }
        }
        for (File file : published) Files.deleteIfExists(file.toPath());
        Files.deleteIfExists(marker.toPath());
        try {
            Files.deleteIfExists(folder.toPath());
        } catch (java.nio.file.DirectoryNotEmptyException ignored) {
            // Other files in the folder belong to the user.
        }
    }

    private static String ownershipName(String ownershipId) throws IOException {
        if (ownershipId == null || !ownershipId.matches("[0-9a-f]{32}"))
            throw new IOException("Invalid archive publication identifier");
        return ".nreader-publish-" + ownershipId.toLowerCase(Locale.US);
    }

    private static boolean isOwnershipMarker(String name) {
        return name != null && name.matches("\\.nreader-publish-[0-9a-f]{32}");
    }

    private static void rollback(File folder, List<MovedPage> moved, boolean identityMarkerCreated,
                                 boolean ownershipMarkerCreated,
                                 int galleryId, File ownershipMarker, boolean folderCreated,
                                 ArchivePublicationException failure) {
        boolean allPagesRolledBack = true;
        for (int index = moved.size() - 1; index >= 0; index--) {
            MovedPage page = moved.get(index);
            if (!page.target.exists()) continue;
            try {
                move(page.target, page.source);
            } catch (IOException rollbackFailure) {
                allPagesRolledBack = false;
                failure.addSuppressed(rollbackFailure);
            }
        }
        if (folder == null) return;
        if (identityMarkerCreated) {
            File marker = new File(folder, "." + galleryId);
            if (marker.exists() && !marker.delete())
                failure.addSuppressed(new IOException("Unable to remove gallery identity during rollback"));
        }
        if (allPagesRolledBack && ownershipMarkerCreated && ownershipMarker != null
            && ownershipMarker.exists() && !ownershipMarker.delete())
            failure.addSuppressed(new IOException("Unable to remove archive publication marker during rollback"));
        if (folderCreated) {
            File[] children = folder.listFiles();
            if (children != null && children.length == 0 && !folder.delete())
                failure.addSuppressed(new IOException("Unable to remove empty download folder during rollback"));
        }
    }

    private static final class MovedPage {
        final File source;
        final File target;

        MovedPage(File source, File target) {
            this.source = source;
            this.target = target;
        }
    }

    private static File findFolder(File root, String pathTitle, int id, String ownershipId) throws IOException {
        if (ownershipId != null) {
            File owned = findOwnedFolder(root, pathTitle, ownershipName(ownershipId));
            if (owned != null) return owned;
        }
        File folder = new File(root, pathTitle);
        if (usable(folder, id)) return folder;
        for (int suffix = 1; suffix < 10000; suffix++) {
            folder = new File(root, pathTitle + GalleryDownloaderV2.DUPLICATE_EXTENSION + suffix);
            if (usable(folder, id)) return folder;
        }
        throw new IOException("Unable to allocate download folder");
    }

    private static File findOwnedFolder(File root, String pathTitle, String marker) throws IOException {
        try (var folders = Files.newDirectoryStream(root.toPath())) {
            for (var folder : folders) {
                String name = folder.getFileName().toString();
                if (pathTitle != null && !name.equals(pathTitle)
                    && !name.startsWith(pathTitle + GalleryDownloaderV2.DUPLICATE_EXTENSION)) continue;
                if (!Files.isDirectory(folder, java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
                var publishedMarker = folder.resolve(marker);
                if (Files.isRegularFile(publishedMarker, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    return folder.toFile();
                if (!Files.notExists(publishedMarker, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    throw storage("Unable to inspect archive publication marker", null);
            }
        } catch (NoSuchFileException ignored) {
            // The download root may not have been created yet.
        }
        return null;
    }

    private static boolean usable(File folder, int id) throws IOException {
        if (!folder.exists()) return true;
        if (new File(folder, "." + id).isFile()) return true;
        File[] markers = folder.listFiles((dir, name) -> GalleryDownloaderV2.ID_FILE.matcher(name).matches());
        if (markers != null && markers.length > 0) return false;
        return new LocalGallery(folder).getId() == id;
    }
}
