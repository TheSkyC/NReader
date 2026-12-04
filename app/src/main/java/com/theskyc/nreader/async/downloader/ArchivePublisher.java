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
        if (Global.DOWNLOADFOLDER == null || pages.isEmpty()) throw new IOException("Download storage is unavailable");
        if (!current.getAsBoolean()) throw new IOException("Archive publish was canceled");
        for (File page : pages) ArchiveImageValidator.validate(page);
        File folder = findFolder(Global.DOWNLOADFOLDER, gallery.getPathTitle(), galleryId);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Unable to create download folder");
        String root = Global.DOWNLOADFOLDER.getCanonicalPath() + File.separator;
        if (!folder.getCanonicalPath().startsWith(root)) throw new IOException("Download folder is unsafe");
        int published = 0;
        for (File page : pages) {
            if (!current.getAsBoolean()) throw new IOException("Archive publish was canceled");
            File target = new File(folder, page.getName()).getCanonicalFile();
            if (!target.getPath().startsWith(folder.getCanonicalPath() + File.separator)) throw new IOException("Archive page target is unsafe");
            if (target.isFile()) {
                try {
                    ArchiveImageValidator.validate(target);
                        progress.accept(++published);
                    continue;
                } catch (IOException corrupted) {
                    File replacement = new File(folder, target.getName() + ".archive-new");
                    Files.move(page.toPath(), replacement.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    Files.move(replacement.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    progress.accept(++published);
                    continue;
                }
            }
            try {
                Files.move(page.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(page.toPath(), target.toPath());
            }
            progress.accept(++published);
        }
        if (!current.getAsBoolean()) throw new IOException("Archive publish was canceled");
        File idFile = new File(folder, "." + galleryId);
        if (!idFile.exists() && !idFile.createNewFile()) throw new IOException("Unable to write gallery identity");
        if (!current.getAsBoolean()) throw new IOException("Archive publish was canceled");
        File nomedia = new File(folder, ".nomedia");
        try (FileWriter writer = new FileWriter(nomedia)) {
            gallery.jsonWrite(writer);
        }
        return folder;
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
