// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ArchiveZipInspectorTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private File zip(String... entries) throws IOException {
        File archive = folder.newFile("archive.zip");
        try (ZipOutputStream output = new ZipOutputStream(new FileOutputStream(archive))) {
            for (String name : entries) {
                output.putNextEntry(new ZipEntry(name));
                output.write(name.getBytes(StandardCharsets.UTF_8));
                output.closeEntry();
            }
        }
        return archive;
    }

    @Test public void extractsAndMapsAllPages() throws Exception {
        File staging = folder.newFolder("staging");
        List<File> pages = ArchiveZipInspector.extractPages(zip("001.jpg", "002.png"), staging, 2);
        assertEquals(2, pages.size());
        assertEquals("001.jpg", pages.get(0).getName());
        assertEquals("002.png", pages.get(1).getName());
    }

    @Test public void rejectsPathTraversalAndUnexpectedEntries() throws Exception {
        File staging = folder.newFolder("staging");
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(zip("../001.jpg"), staging, 1));
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(zip("001.jpg", "cover.txt"), staging, 1));
    }

    @Test public void rejectsDuplicateOrMissingPages() throws Exception {
        File staging = folder.newFolder("staging");
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(zip("001.jpg", "001.png"), staging, 2));
        assertThrows(IOException.class, () -> ArchiveZipInspector.extractPages(zip("002.jpg"), staging, 2));
    }
}
