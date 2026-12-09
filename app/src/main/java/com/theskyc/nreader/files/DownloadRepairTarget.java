package com.theskyc.nreader.files;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;

/** Storage identity retained from inspection through repair publication. */
public final class DownloadRepairTarget {
    public final File folder;
    private final File marker;
    private final String canonicalPath;
    private final BasicFileAttributes directoryIdentity;
    private final BasicFileAttributes markerIdentity;

    public DownloadRepairTarget(File folder, int galleryId) throws IOException {
        this.folder = folder;
        marker = new File(folder, "." + galleryId);
        canonicalPath = folder.getCanonicalPath();
        directoryIdentity = Files.readAttributes(folder.toPath(), BasicFileAttributes.class);
        markerIdentity = Files.readAttributes(marker.toPath(), BasicFileAttributes.class);
        if (!directoryIdentity.isDirectory() || !markerIdentity.isRegularFile()
            || Files.isSymbolicLink(folder.toPath()) || Files.isSymbolicLink(marker.toPath()))
            throw new IOException("Invalid repair target");
    }

    public boolean isCurrent() {
        try {
            return folder.getCanonicalPath().equals(canonicalPath)
                && sameDirectory(Files.readAttributes(folder.toPath(), BasicFileAttributes.class))
                && same(markerIdentity, Files.readAttributes(marker.toPath(), BasicFileAttributes.class));
        } catch (IOException | SecurityException unavailable) { return false; }
    }

    private static boolean same(BasicFileAttributes first, BasicFileAttributes second) {
        return first.fileKey() != null ? first.fileKey().equals(second.fileKey())
            : second.fileKey() == null && first.size() == second.size()
                && first.lastModifiedTime().equals(second.lastModifiedTime());
    }

    private boolean sameDirectory(BasicFileAttributes current) {
        return current.isDirectory() && (directoryIdentity.fileKey() == null
            ? current.fileKey() == null : directoryIdentity.fileKey().equals(current.fileKey()));
    }
}
