package com.theskyc.nreader.components.reader;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.files.GalleryFolder;
import com.theskyc.nreader.settings.Login;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;

/** Immutable one-based page identity captured before any dialog or permission request. */
public final class PageActionTarget {
    public final int galleryId;
    public final int page;
    public final Object source;
    public final String link;
    public final long restoreGeneration;
    private final File folder;
    private boolean sourceResolved;
    private BasicFileAttributes fileIdentity;
    private BasicFileAttributes folderIdentity;

    public PageActionTarget(GenericGallery gallery, GalleryFolder directory, int page) {
        this(gallery, directory, page, directory == null ? null : directory.getPage(page));
    }

    public PageActionTarget(GenericGallery gallery, GalleryFolder directory, int page, File localSource) {
        if (page < 1 || page > gallery.getPageCount()) throw new IllegalArgumentException("Invalid action page");
        galleryId = gallery.getId();
        this.page = page;
        folder = directory == null ? null : directory.getFolder();
        source = directory != null ? localSource
            : gallery instanceof Gallery ? ((Gallery) gallery).getHighPage(page - 1) : null;
        link = galleryId > 0 ? gallery.sharePageUrl(page - 1) : null;
        restoreGeneration = Login.onlineTagsRestoreGeneration();
    }

    public boolean isCurrent() {
        return restoreGeneration == Login.onlineTagsRestoreGeneration() && !Login.isRestoringTagData();
    }

    /** Worker-only snapshot; a missing or replaced local source requires a fresh selection. */
    public synchronized void captureSource() {
        if (sourceResolved) return;
        sourceResolved = true;
        if (!isCurrent() || !(source instanceof File)) return;
        try {
            fileIdentity = Files.readAttributes(((File) source).toPath(), BasicFileAttributes.class);
            if (folder != null) folderIdentity = Files.readAttributes(folder.toPath(), BasicFileAttributes.class);
        } catch (IOException | SecurityException unavailable) {
            fileIdentity = null;
        }
    }

    public synchronized boolean sourceAvailable() {
        if (!sourceResolved || !isCurrent() || source == null) return false;
        if (!(source instanceof File)) return true;
        try {
            File file = (File) source;
            BasicFileAttributes current = Files.readAttributes(file.toPath(), BasicFileAttributes.class);
            if (fileIdentity == null || !current.isRegularFile() || !file.canRead()
                || current.size() != fileIdentity.size()
                || !current.lastModifiedTime().equals(fileIdentity.lastModifiedTime())
                || !sameFile(current, fileIdentity)) return false;
            if (folder == null) return true;
            BasicFileAttributes parent = Files.readAttributes(folder.toPath(), BasicFileAttributes.class);
            return folderIdentity != null && parent.isDirectory() && sameFile(parent, folderIdentity);
        } catch (IOException | SecurityException unavailable) {
            return false;
        }
    }

    private static boolean sameFile(BasicFileAttributes first, BasicFileAttributes second) {
        return first.fileKey() != null ? first.fileKey().equals(second.fileKey())
            : second.fileKey() == null && (first.isDirectory()
                || first.creationTime().equals(second.creationTime()));
    }
}
