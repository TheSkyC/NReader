// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Base64;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ArchiveZipInspectorTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private static final byte[] PNG = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/p3sAAAAASUVORK5CYII=");

    private File zip(String... entries) throws IOException {
        return zipWithPageCount(2, entries);
    }

    private File zipWithPageCount(int pageCount, String... entries) throws IOException {
        File archive = folder.newFile("archive.zip");
        try (ZipOutputStream output = new ZipOutputStream(new FileOutputStream(archive))) {
            for (String name : entries) {
                output.putNextEntry(new ZipEntry(name));
                output.write("meta.json".equals(name)
                    ? ("{\"id\":1,\"num_pages\":" + pageCount + "}")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)
                    : PNG);
                output.closeEntry();
            }
        }
        return archive;
    }

    @Test public void extractsAndMapsAllPages() throws Exception {
        File staging = folder.newFolder("staging");
        List<File> pages = ArchiveZipInspector.extractPages(zip("meta.json", "001.png", "002.png"), staging, 2, false);
        assertEquals(2, pages.size());
        assertEquals("1.png", pages.get(0).getName());
        assertEquals("2.png", pages.get(1).getName());
    }

    @Test public void rejectsPathTraversalAndUnexpectedEntries() throws Exception {
        File staging = folder.newFolder("staging");
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(zip("../001.png"), staging, 1));
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(zip("nested/../001.png"), staging, 1));
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(zip("001.png", "cover.txt"), staging, 1));
    }

    @Test public void rejectsDuplicateOrMissingPages() throws Exception {
        File staging = folder.newFolder("staging");
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(zip("001.png", "001.png"), staging, 2));
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(zip("meta.json", "002.png"), staging, 2));
    }

    @Test public void rejectsArchiveWithTruncatedCentralDirectory() throws Exception {
        File archive = zip("meta.json", "001.png", "002.png");
        byte[] bytes = Files.readAllBytes(archive.toPath());
        int centralDirectory = -1;
        for (int index = 0; index <= bytes.length - 4; index++) {
            if ((bytes[index] & 0xff) == 0x50 && (bytes[index + 1] & 0xff) == 0x4b
                && (bytes[index + 2] & 0xff) == 0x01 && (bytes[index + 3] & 0xff) == 0x02) {
                centralDirectory = index;
                break;
            }
        }
        if (centralDirectory < 0) throw new AssertionError("ZIP fixture has no central directory");
        Files.write(archive.toPath(), java.util.Arrays.copyOf(bytes, centralDirectory));

        File staging = folder.newFolder("truncated-central-directory");
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(archive, staging, 2, false));
    }

    @Test public void rejectsExtremeCompressionRatio() throws Exception {
        File archive = folder.newFile("compression-ratio.zip");
        byte[] expanded = new byte[32 * 1024 * 1024];
        try (ZipOutputStream output = new ZipOutputStream(new FileOutputStream(archive))) {
            output.putNextEntry(new ZipEntry("meta.json"));
            output.write("{\"id\":1,\"num_pages\":1}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            output.closeEntry();
            output.putNextEntry(new ZipEntry("1.png"));
            output.write(expanded);
            output.closeEntry();
        }

        File staging = folder.newFolder("compression-ratio-staging");
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(archive, staging, 1, false));
    }

    @Test public void rejectsPageNamesThatNormalizeToTheSameOutput() throws Exception {
        File staging = folder.newFolder("normalized-duplicates");
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(
            zip("meta.json", "001.png", "1.png", "002.png"), staging, 2, 1,
            java.util.Arrays.asList("png", "png"), false));
    }

    @Test public void selectsGalleryFormatWhenArchiveContainsAnAlternatePageFormat() throws Exception {
        File staging = folder.newFolder("alternate-format");
        List<File> pages = ArchiveZipInspector.extractPages(
            zip("meta.json", "1.png", "1.jpg", "2.jpg"), staging, 2, 1,
            java.util.Arrays.asList("jpg", "jpg"), false);
        assertEquals("1.jpg", pages.get(0).getName());
        assertEquals("2.jpg", pages.get(1).getName());
    }

    @Test public void mapsOfficialArchiveAlternateFormatToGalleryManifest() throws Exception {
        File staging = folder.newFolder("official-alternate-format");
        String[] entries = {
            "meta.json", "1.jpg", "2.jpg", "3.jpg", "4.jpg", "5.jpg", "6.jpg", "7.jpg",
            "8.jpg", "9.jpg", "10.png", "10.jpg", "11.jpg", "12.jpg", "13.jpg", "14.jpg"
        };
        List<String> expected = java.util.Collections.nCopies(14, "jpg");
        List<File> pages = ArchiveZipInspector.extractPages(
            zipWithPageCount(14, entries), staging, 14, 1, expected, false);
        assertEquals(14, pages.size());
        assertEquals("10.jpg", pages.get(9).getName());
    }

    @Test public void rejectsMetadataForAnotherGallery() throws Exception {
        File staging = folder.newFolder("wrong-gallery");
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(
            zip("meta.json", "1.png", "2.png"), staging, 2, 42, java.util.Arrays.asList("png", "png")));
    }

    @Test public void rejectsSymlinkedPageTargetWithoutChangingExternalFile() throws Exception {
        File staging = folder.newFolder("symlink-target");
        File external = folder.newFile("external-page.png");
        byte[] original = new byte[]{11, 12, 13};
        Files.write(external.toPath(), original);
        File target = new File(staging, "1.png");
        try {
            Files.createSymbolicLink(target.toPath(), external.toPath());
        } catch (UnsupportedOperationException | IOException | SecurityException exception) {
            Assume.assumeTrue("Symbolic links are unavailable", false);
            return;
        }

        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(
            zipWithPageCount(1, "meta.json", "1.png"), staging, 1, false));

        org.junit.Assert.assertTrue(Files.isSymbolicLink(target.toPath()));
        org.junit.Assert.assertArrayEquals(original, Files.readAllBytes(external.toPath()));
    }
}
