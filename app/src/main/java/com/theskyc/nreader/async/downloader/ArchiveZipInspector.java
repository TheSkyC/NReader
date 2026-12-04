// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Extracts only safe, page-like archive entries into task-private staging. */
public final class ArchiveZipInspector {
    private static final long MAX_ENTRY_BYTES = 64L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;
    private static final int MAX_ENTRIES = 10000;
    private static final java.util.regex.Pattern PAGE = java.util.regex.Pattern.compile("(?:^|.*/)(?:0*)([1-9][0-9]{0,5})\\.(jpg|jpeg|png|gif|webp)$", java.util.regex.Pattern.CASE_INSENSITIVE);

    private ArchiveZipInspector() { }

    public static List<File> extractPages(@NonNull File archive, @NonNull File staging, int expectedPages) throws IOException {
        if (!archive.isFile() || !staging.isDirectory() || expectedPages <= 0) throw new IOException("Archive input is unavailable");
        List<File> pages = new ArrayList<>();
        Set<String> names = new HashSet<>();
        Set<Integer> pageNumbers = new HashSet<>();
        long total = 0;
        int entries = 0;
        try (InputStream input = new FileInputStream(archive); ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) throw new IOException("Archive has too many entries");
                if (entry.isDirectory()) continue;
                String raw = entry.getName();
                String normalized = normalize(raw);
                java.util.regex.Matcher matcher = PAGE.matcher(normalized);
                if (!matcher.matches()) throw new IOException("Archive contains an unexpected entry");
                int page = Integer.parseInt(matcher.group(1));
                if (page < 1 || page > expectedPages || !pageNumbers.add(page)) throw new IOException("Archive page map is invalid");
                if (!names.add(normalized.toLowerCase(Locale.US))) throw new IOException("Archive contains duplicate entries");
                File target = new File(staging, String.format(Locale.US, "%03d.%s", page, matcher.group(2).toLowerCase(Locale.US))).getCanonicalFile();
                String prefix = staging.getCanonicalPath() + File.separator;
                if (!target.getPath().startsWith(prefix)) throw new IOException("Archive entry escapes staging");
                long written = 0;
                try (FileOutputStream output = new FileOutputStream(target)) {
                    byte[] buffer = new byte[32768];
                    int count;
                    while ((count = zip.read(buffer)) != -1) {
                        written += count;
                        total += count;
                        if (written > MAX_ENTRY_BYTES || total > MAX_TOTAL_BYTES) throw new IOException("Archive contents are too large");
                        output.write(buffer, 0, count);
                    }
                }
                if (written == 0) throw new IOException("Archive contains an empty page");
                pages.add(target);
            }
        }
        if (pages.size() != expectedPages || pageNumbers.size() != expectedPages) throw new IOException("Archive is missing pages");
        pages.sort((left, right) -> left.getName().compareToIgnoreCase(right.getName()));
        return pages;
    }

    private static String normalize(String raw) throws IOException {
        if (raw == null || raw.indexOf('\\') >= 0 || raw.startsWith("/") || raw.matches("^[A-Za-z]:.*"))
            throw new IOException("Archive path is unsafe");
        Path path = Path.of(raw).normalize();
        String normalized = path.toString().replace('\\', '/');
        if (normalized.isEmpty() || normalized.startsWith("../") || normalized.equals("..") || normalized.contains("/../"))
            throw new IOException("Archive path is unsafe");
        return normalized;
    }
}
