// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.settings.Global;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.ArrayList;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Publishes verified archive pages into the existing gallery folder contract. */
final class ArchivePublisher {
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
        if (Global.DOWNLOADFOLDER == null || pages.isEmpty())
            throw storage("Download storage is unavailable", null);
        ensureCurrent(current);
        for (File page : pages) ArchiveImageValidator.validate(page);
        File folder = null;
        boolean folderCreated = false;
        boolean markerCreated = false;
        File metadataTemp = null;
        List<MovedPage> moved = new ArrayList<>();
        try {
            folder = findFolder(Global.DOWNLOADFOLDER, gallery.getPathTitle(), galleryId);
            if (!folder.isDirectory()) {
                if (!folder.mkdirs() && !folder.isDirectory())
                    throw storage("Unable to create download folder", null);
                folderCreated = true;
            }
            String root = Global.DOWNLOADFOLDER.getCanonicalPath() + File.separator;
            if (!folder.getCanonicalPath().startsWith(root))
                throw storage("Download folder is unsafe", null);
            preflight(folder, galleryId);
            int published = 0;
            for (File page : pages) {
                ensureCurrent(current);
                File target = new File(folder, page.getName()).getCanonicalFile();
                if (!target.getPath().startsWith(folder.getCanonicalPath() + File.separator))
                    throw storage("Archive page target is unsafe", null);
                move(page, target);
                moved.add(new MovedPage(page, target));
                progress.accept(++published);
            }
            ensureCurrent(current);
            File idFile = new File(folder, "." + galleryId);
            if (!idFile.exists()) {
                if (!idFile.createNewFile()) throw storage("Unable to write gallery identity", null);
                markerCreated = true;
            }
            ensureCurrent(current);
            File nomedia = new File(folder, ".nomedia");
            if (!nomedia.exists()) {
                metadataTemp = File.createTempFile(".nomedia-", ".tmp", folder);
                try (FileWriter writer = new FileWriter(metadataTemp)) {
                    gallery.jsonWrite(writer);
                }
                move(metadataTemp, nomedia);
                metadataTemp = null;
            }
            return folder;
        } catch (ArchivePublicationException exception) {
            rollback(folder, moved, markerCreated, galleryId, metadataTemp, folderCreated, exception);
            throw exception;
        } catch (IOException exception) {
            ArchivePublicationException failure = storage(exception.getMessage(), exception);
            rollback(folder, moved, markerCreated, galleryId, metadataTemp, folderCreated, failure);
            throw failure;
        } catch (RuntimeException exception) {
            ArchivePublicationException failure = storage("Archive publication failed", exception);
            rollback(folder, moved, markerCreated, galleryId, metadataTemp, folderCreated, failure);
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

    private static void preflight(File folder, int galleryId) throws IOException {
        File[] children = folder.listFiles();
        if (children == null) throw storage("Unable to inspect download folder", null);
        for (File child : children) {
            String name = child.getName();
            if (child.isFile() && (name.equals(".nomedia") || name.equals("." + galleryId))) continue;
            throw new ArchivePublicationException(ArchivePublicationException.Kind.CONFLICT,
                "Archive publication conflicts with existing gallery content");
        }
    }

    private static void rollback(File folder, List<MovedPage> moved, boolean markerCreated,
                                 int galleryId, File metadataTemp, boolean folderCreated,
                                 ArchivePublicationException failure) {
        if (metadataTemp != null) metadataTemp.delete();
        for (int index = moved.size() - 1; index >= 0; index--) {
            MovedPage page = moved.get(index);
            if (!page.target.exists() || page.source.exists()) continue;
            try {
                move(page.target, page.source);
            } catch (IOException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
        }
        if (folder == null) return;
        if (markerCreated) {
            File marker = new File(folder, "." + galleryId);
            if (marker.exists() && !marker.delete())
                failure.addSuppressed(new IOException("Unable to remove gallery identity during rollback"));
        }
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

    private static File findFolder(File root, String pathTitle, int id) throws IOException {
        File folder = new File(root, pathTitle);
        if (usable(folder, id)) return folder;
        for (int suffix = 1; suffix < 10000; suffix++) {
            folder = new File(root, pathTitle + GalleryDownloaderV2.DUPLICATE_EXTENSION + suffix);
            if (usable(folder, id)) return folder;
        }
        throw new IOException("Unable to allocate download folder");
    }

    private static boolean usable(File folder, int id) throws IOException {
        if (!folder.exists()) return true;
        if (new File(folder, "." + id).isFile()) return true;
        File[] markers = folder.listFiles((dir, name) -> GalleryDownloaderV2.ID_FILE.matcher(name).matches());
        if (markers != null && markers.length > 0) return false;
        return new LocalGallery(folder).getId() == id;
    }
}
