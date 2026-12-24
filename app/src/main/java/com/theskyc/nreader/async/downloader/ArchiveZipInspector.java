// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import android.util.JsonReader;
import android.util.JsonToken;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** Extracts only safe, page-like archive entries into task-private staging. */
public final class ArchiveZipInspector {
    private static final long MAX_ENTRY_BYTES = 64L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;
    private static final long MAX_COMPRESSION_RATIO = 1000;
    private static final long COMPRESSION_RATIO_SLACK_BYTES = 4096;
    private static final int MAX_ENTRIES = 10000;
    private static final int MAX_NAME_CHARS = 255;
    private static final java.util.regex.Pattern PAGE = java.util.regex.Pattern.compile("0*([1-9][0-9]{0,5})\\.(jpg|jpeg|png|gif|webp)$", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final long MAX_META_BYTES = 1024L * 1024;

    private ArchiveZipInspector() { }

    public static List<File> extractPages(@NonNull File archive, @NonNull File staging, int expectedPages) throws IOException {
        return extractPages(archive, staging, expectedPages, -1, null, true);
    }

    static List<File> extractPages(@NonNull File archive, @NonNull File staging, int expectedPages,
                                   boolean validateImages) throws IOException {
        return extractPages(archive, staging, expectedPages, -1, null, validateImages);
    }

    static List<File> extractPages(@NonNull File archive, @NonNull File staging, int expectedPages,
                                   int expectedGalleryId, List<String> expectedExtensions) throws IOException {
        return extractPages(archive, staging, expectedPages, expectedGalleryId, expectedExtensions, true);
    }

    static List<File> extractPages(@NonNull File archive, @NonNull File staging, int expectedPages,
                                           int expectedGalleryId, List<String> expectedExtensions,
                                           boolean validateImages) throws IOException {
        if (!archive.isFile() || !staging.isDirectory() || expectedPages <= 0) throw new IOException("Archive input is unavailable");
        Map<Integer, File> selectedPages = new HashMap<>();
        Map<Integer, String> selectedExtensions = new HashMap<>();
        Map<Integer, Integer> selectedRanks = new HashMap<>();
        Map<String, Long> centralEntrySizes = readCentralDirectory(archive);
        Set<String> names = new HashSet<>();
        Set<String> outputNames = new HashSet<>();
        long total = 0;
        int entries = 0;
        boolean metaSeen = false;
        ArchiveMetadata metadata = null;
        try (InputStream input = new FileInputStream(archive); ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) throw new IOException("Archive has too many entries");
                Long compressedSize = centralEntrySizes.remove(entry.getName());
                if (compressedSize == null) throw new IOException("Archive directory does not match its entries");
                if (entry.isDirectory()) throw new IOException("Archive contains an unexpected directory");
                String raw = entry.getName();
                if (raw == null || raw.length() > MAX_NAME_CHARS) throw new IOException("Archive entry name is invalid");
                String normalized = normalize(raw);
                if ("meta.json".equalsIgnoreCase(normalized)) {
                    if (metaSeen) throw new IOException("Archive contains duplicate metadata");
                    metadata = readMetadata(zip);
                    metaSeen = true;
                    continue;
                }
                java.util.regex.Matcher matcher = PAGE.matcher(normalized);
                if (!matcher.matches()) throw new IOException("Archive contains an unexpected entry");
                int page = Integer.parseInt(matcher.group(1));
                String extension = matcher.group(2).toLowerCase(Locale.US);
                if (page < 1 || page > expectedPages) throw new IOException("Archive page map is invalid");
                if (!names.add(normalized.toLowerCase(Locale.US))) throw new IOException("Archive contains duplicate entries");
                if (!outputNames.add(page + "." + extension))
                    throw new IOException("Archive pages collide after normalization");
                File targetFile = new File(staging, page + "." + extension);
                if (Files.isSymbolicLink(targetFile.toPath())) throw new IOException("Archive staging contains an unsafe link");
                Path target = targetFile.getCanonicalFile().toPath();
                if (!target.startsWith(staging.getCanonicalFile().toPath())) throw new IOException("Archive entry escapes staging");
                if (targetFile.exists() && !targetFile.delete()) throw new IOException("Unable to reset staged archive page");
                long written = 0;
                try (java.io.OutputStream output = Files.newOutputStream(targetFile.toPath(),
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                    byte[] buffer = new byte[32768];
                    int count;
                    while ((count = zip.read(buffer)) != -1) {
                        written += count;
                        total += count;
                        if (written > MAX_ENTRY_BYTES || total > MAX_TOTAL_BYTES) throw new IOException("Archive contents are too large");
                        if (exceedsCompressionRatio(written, compressedSize))
                            throw new IOException("Archive entry compression ratio is unsafe");
                        output.write(buffer, 0, count);
                    }
                }
                if (written == 0) throw new IOException("Archive contains an empty page");
                if (validateImages) ArchiveImageValidator.validate(targetFile);
                String expectedExtension = expectedExtensions != null && page <= expectedExtensions.size()
                    ? expectedExtensions.get(page - 1) : null;
                int rank = expectedExtension == null ? extensionRank(extension)
                    : expectedExtension.equals(extension) ? 100 : 0;
                Integer previousRank = selectedRanks.get(page);
                if (previousRank == null || rank > previousRank) {
                    File previous = selectedPages.put(page, targetFile);
                    selectedExtensions.put(page, extension);
                    selectedRanks.put(page, rank);
                    if (previous != null && previous.exists() && !previous.delete())
                        throw new IOException("Unable to discard duplicate archive page");
                } else if (!targetFile.delete()) {
                    throw new IOException("Unable to discard duplicate archive page");
                }
            }
        }
        if (!centralEntrySizes.isEmpty() || !metaSeen || metadata == null || metadata.pages != expectedPages
            || expectedGalleryId > 0 && metadata.galleryId != expectedGalleryId
            || selectedPages.size() != expectedPages
            || expectedExtensions != null && expectedExtensions.size() != expectedPages
            || expectedExtensions != null && selectedRanks.values().stream().anyMatch(rank -> rank != 100))
            throw new IOException("Archive metadata or page map is invalid");
        List<File> pages = new ArrayList<>(expectedPages);
        for (int page = 1; page <= expectedPages; page++) {
            File file = selectedPages.get(page);
            if (file == null) throw new IOException("Archive is missing pages");
            pages.add(file);
        }
        return pages;
    }

    private static Map<String, Long> readCentralDirectory(File archive) throws IOException {
        Map<String, Long> entries = new HashMap<>();
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> centralEntries = zip.entries();
            int count = 0;
            while (centralEntries.hasMoreElements()) {
                ZipEntry entry = centralEntries.nextElement();
                if (++count > MAX_ENTRIES) throw new IOException("Archive has too many entries");
                if (entries.put(entry.getName(), entry.getCompressedSize()) != null)
                    throw new IOException("Archive contains duplicate entries");
            }
        }
        return entries;
    }

    private static boolean exceedsCompressionRatio(long uncompressedBytes, long compressedBytes) {
        if (compressedBytes < 0) return false;
        if (compressedBytes == 0) return uncompressedBytes > 0;
        long allowed;
        if (compressedBytes > (MAX_ENTRY_BYTES - COMPRESSION_RATIO_SLACK_BYTES) / MAX_COMPRESSION_RATIO) {
            allowed = MAX_ENTRY_BYTES;
        } else {
            allowed = compressedBytes * MAX_COMPRESSION_RATIO + COMPRESSION_RATIO_SLACK_BYTES;
        }
        return uncompressedBytes > allowed;
    }

    private static ArchiveMetadata readMetadata(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (count > MAX_META_BYTES - bytes.size()) throw new IOException("Archive metadata is too large");
            bytes.write(buffer, 0, count);
        }
        try (JsonReader reader = new JsonReader(new InputStreamReader(
            new ByteArrayInputStream(bytes.toByteArray()), StandardCharsets.UTF_8))) {
            reader.setLenient(false);
            reader.beginObject();
            int pages = -1;
            int galleryId = -1;
            while (reader.hasNext()) {
                String name = reader.nextName();
                if ("num_pages".equals(name) && reader.peek() == JsonToken.NUMBER) {
                    if (pages >= 0) throw new IOException("Archive metadata is invalid");
                    pages = reader.nextInt();
                } else if ("id".equals(name) && reader.peek() == JsonToken.NUMBER) {
                    if (galleryId > 0) throw new IOException("Archive metadata is invalid");
                    galleryId = reader.nextInt();
                } else {
                    reader.skipValue();
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT || pages <= 0 || galleryId <= 0)
                throw new IOException("Archive metadata is invalid");
            return new ArchiveMetadata(galleryId, pages);
        } catch (RuntimeException exception) {
            throw new IOException("Archive metadata is invalid");
        }
    }

    private static final class ArchiveMetadata {
        final int galleryId;
        final int pages;

        ArchiveMetadata(int galleryId, int pages) {
            this.galleryId = galleryId;
            this.pages = pages;
        }
    }

    private static int extensionRank(String extension) {
        if ("jpg".equals(extension) || "jpeg".equals(extension)) return 4;
        if ("png".equals(extension)) return 3;
        if ("webp".equals(extension)) return 2;
        return 1;
    }

    static boolean hasZipSignature(File archive) throws IOException {
        if (archive == null || !archive.isFile() || archive.length() < 22) return false;
        try (RandomAccessFile input = new RandomAccessFile(archive, "r")) {
            byte[] signature = new byte[4];
            input.readFully(signature);
            if (signature[0] == 'P' && signature[1] == 'K' && signature[2] == 3 && signature[3] == 4) return true;
            long tailLength = Math.min(archive.length(), 65557);
            byte[] tail = new byte[(int) tailLength];
            input.seek(archive.length() - tailLength);
            input.readFully(tail);
            for (int i = tail.length - 22; i >= Math.max(0, tail.length - 65557); i--) {
                if (tail[i] == 'P' && tail[i + 1] == 'K' && tail[i + 2] == 5 && tail[i + 3] == 6) return true;
            }
            return false;
        }
    }

    private static String normalize(String raw) throws IOException {
        if (raw == null || raw.indexOf('\0') >= 0 || raw.indexOf('\\') >= 0 || raw.startsWith("/")
            || raw.matches("^[A-Za-z]:.*"))
            throw new IOException("Archive path is unsafe");
        for (String segment : raw.split("/", -1)) {
            if ("..".equals(segment)) throw new IOException("Archive path is unsafe");
        }
        StringBuilder normalizedPath = new StringBuilder(raw.length());
        for (String segment : raw.split("/", -1)) {
            if (segment.isEmpty() || ".".equals(segment)) continue;
            if (normalizedPath.length() > 0) normalizedPath.append('/');
            normalizedPath.append(segment);
        }
        String normalized = normalizedPath.toString();
        if (normalized.isEmpty() || normalized.startsWith("../") || normalized.equals("..") || normalized.contains("/../"))
            throw new IOException("Archive path is unsafe");
        return normalized;
    }
}
