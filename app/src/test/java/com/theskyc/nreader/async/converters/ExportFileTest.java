// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.converters;

import android.graphics.Bitmap;
import android.graphics.Color;

import com.theskyc.nreader.api.local.LocalGallery;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.RuntimeEnvironment;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class ExportFileTest {
    @Test
    public void sanitizesPathCharactersAndProvidesFallbackName() {
        assertEquals("title___name", ExportFile.safeBaseName(" title:/\\name ", 4));
        assertEquals("gallery-4", ExportFile.safeBaseName("...", 4));
        assertTrue(ExportFile.safeBaseName("a".repeat(200), 4).length() <= 120);
    }

    @Test
    public void reservesUniqueNameAndPublishesAtomically() throws Exception {
        File directory = Files.createTempDirectory("nreader-export-test").toFile();
        try {
            ExportFile first = ExportFile.create(directory, "same", 1, ".zip");
            Files.write(first.getTemporaryFile().toPath(), new byte[]{1, 2, 3});
            first.publish();
            first.close();
            ExportFile second = ExportFile.create(directory, "same", 1, ".zip");
            assertTrue(second.getOutputFile().getName().contains("(2)"));
            second.close();
            assertTrue(new File(directory, "same.zip").isFile());
            assertFalse(new File(directory, "same.zip.part").exists());
        } finally {
            delete(directory);
        }
    }

    @Test
    public void galleryCanBeReconstructedFromPersistedDirectoryPath() throws Exception {
        File directory = Files.createTempDirectory("nreader-gallery-restore").toFile();
        try {
            Files.write(new File(directory, ".214").toPath(), new byte[0]);
            Files.write(new File(directory, ".nomedia").toPath(), "{\"num_pages\":1}".getBytes(StandardCharsets.UTF_8));
            Files.write(new File(directory, "001.png").toPath(), new byte[]{1, 2, 3});

            LocalGallery restored = CreatePdfOrZip.loadGallery(directory.getAbsolutePath());

            assertTrue(restored != null && restored.isValid());
            assertEquals(214, restored.getId());
            assertEquals(1, restored.getPageCount());
        } finally {
            delete(directory);
        }
    }

    @Test
    public void sparseGalleryExportsAllExistingPagesInNumericOrder() throws Exception {
        File directory = Files.createTempDirectory("nreader-sparse-export").toFile();
        try {
            Files.write(new File(directory, ".214").toPath(), new byte[0]);
            Files.write(new File(directory, ".nomedia").toPath(), "{\"num_pages\":2}".getBytes(StandardCharsets.UTF_8));
            Files.write(new File(directory, "010.png").toPath(), new byte[]{10});
            Files.write(new File(directory, "002.jpg").toPath(), new byte[]{2});
            LocalGallery gallery = CreatePdfOrZip.loadGallery(directory.getAbsolutePath());
            List<com.theskyc.nreader.files.PageFile> pages = CreatePdfOrZip.exportPages(gallery);
            assertEquals(2, pages.size());
            assertEquals("002.jpg", pages.get(0).getName());
            assertEquals("010.png", pages.get(1).getName());
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
                for (File page : pages) CreatePdfOrZip.writeZipPage(zip, page);
            }
            List<String> names = new ArrayList<>();
            try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                java.util.zip.ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) names.add(entry.getName());
            }
            assertEquals(java.util.Arrays.asList("002.jpg", "010.png"), names);
        } finally {
            delete(directory);
        }
    }

    @Test
    public void stoppedZipCopyRemovesUnpublishedOutput() throws Exception {
        File directory = Files.createTempDirectory("nreader-stopped-export").toFile();
        try {
            File page = new File(directory, "page.png");
            Files.write(page.toPath(), new byte[32768]);
            AtomicInteger checks = new AtomicInteger();
            File output;
            File temporary;
            try (ExportFile export = ExportFile.create(directory, "stopped", 1, ".zip")) {
                output = export.getOutputFile();
                temporary = export.getTemporaryFile();
                try (ZipOutputStream zip = new ZipOutputStream(new java.io.FileOutputStream(temporary))) {
                    assertThrows(IOException.class, () -> CreatePdfOrZip.writeZipPage(zip, page,
                        () -> checks.incrementAndGet() >= 3));
                }
            }
            assertFalse(output.exists());
            assertFalse(temporary.exists());
        } finally {
            delete(directory);
        }
    }

    @Test
    public void stoppedPublicationGateRejectsCommitWithoutBlockingInFlightCommit() throws Exception {
        CreatePdfOrZip.PublicationGate stopped = new CreatePdfOrZip.PublicationGate();
        stopped.stop(() -> {});
        assertThrows(IOException.class, () -> stopped.commit(() -> false, () -> { throw new AssertionError(); }));
        assertThrows(IOException.class, () -> new CreatePdfOrZip.PublicationGate().commit(() -> true, () -> { throw new AssertionError(); }));

        CreatePdfOrZip.PublicationGate gate = new CreatePdfOrZip.PublicationGate();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch stoppedAfterCommit = new CountDownLatch(1);
        AtomicBoolean committed = new AtomicBoolean();
        Thread writer = new Thread(() -> {
            try {
                gate.commit(() -> false, () -> {
                    entered.countDown();
                    try {
                        if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IOException(exception);
                    }
                    committed.set(true);
                });
            } catch (IOException exception) {
                throw new AssertionError(exception);
            }
        });
        Thread stopper = new Thread(() -> gate.stop(stoppedAfterCommit::countDown));
        writer.start();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        stopper.start();
        try {
            assertTrue(stoppedAfterCommit.await(5, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            writer.join(5000);
            stopper.join(5000);
        }
        assertTrue(committed.get());
        assertEquals(0, stoppedAfterCommit.getCount());
        assertThrows(IOException.class, () -> gate.commit(() -> false, () -> { throw new AssertionError(); }));
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void pdfRejectsCorruptPageBeforeCreatingDocumentPage() throws Exception {
        File directory = Files.createTempDirectory("nreader-pdf-export").toFile();
        try {
            File invalid = new File(directory, "corrupt.png");
            Files.write(invalid.toPath(), new byte[]{1, 2, 3});
            assertThrows(IOException.class, () -> PdfPageWriter.append(null, invalid, () -> false));
        } finally {
            delete(directory);
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void pdfExports512PagesWithColorsAndTransparency() throws Exception {
        File directory = Files.createTempDirectory("nreader-large-pdf").toFile();
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication());
        try {
            File pageFile = new File(directory, "page.png");
            Bitmap bitmap = Bitmap.createBitmap(16, 24, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.RED);
            bitmap.setPixel(0, 0, Color.TRANSPARENT);
            try (java.io.FileOutputStream output = new java.io.FileOutputStream(pageFile)) {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
            } finally {
                bitmap.recycle();
            }
            File pdf = new File(directory, "large.pdf");
            try (PDDocument document = new PDDocument(MemoryUsageSetting.setupTempFileOnly().setTempDir(directory))) {
                for (int index = 0; index < 512; index++) {
                    PdfPageWriter.append(document, pageFile, () -> false);
                }
                document.save(pdf);
            }
            try (PDDocument document = PDDocument.load(pdf, MemoryUsageSetting.setupTempFileOnly().setTempDir(directory))) {
                assertEquals(512, document.getNumberOfPages());
                for (int index : new int[]{0, 511}) {
                    PDPage page = document.getPage(index);
                    assertEquals(16f, page.getMediaBox().getWidth(), 0f);
                    assertEquals(24f, page.getMediaBox().getHeight(), 0f);
                    COSName name = page.getResources().getXObjectNames().iterator().next();
                    PDImageXObject image = (PDImageXObject) page.getResources().getXObject(name);
                    try (java.io.InputStream pixels = image.getCOSObject().createInputStream();
                         java.io.InputStream alpha = image.getSoftMask().getCOSObject().createInputStream()) {
                        byte[] colors = new byte[16 * 24 * 3];
                        byte[] opacity = new byte[16 * 24];
                        assertEquals(colors.length, pixels.readNBytes(colors, 0, colors.length));
                        assertEquals(opacity.length, alpha.readNBytes(opacity, 0, opacity.length));
                        int redPixel = (16 + 1) * 3;
                        assertEquals(255, colors[redPixel] & 0xff);
                        assertEquals(0, colors[redPixel + 1] & 0xff);
                        assertEquals(0, colors[redPixel + 2] & 0xff);
                        assertEquals(0, opacity[0]);
                        assertEquals(255, opacity[17] & 0xff);
                    }
                }
            }
        } finally {
            delete(directory);
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void stoppedPdfPageDoesNotPublishPartialOutput() throws Exception {
        File directory = Files.createTempDirectory("nreader-stopped-pdf").toFile();
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication());
        try {
            File page = new File(directory, "page.png");
            Bitmap bitmap = Bitmap.createBitmap(16, 24, Bitmap.Config.ARGB_8888);
            try (java.io.FileOutputStream output = new java.io.FileOutputStream(page)) {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
            } finally {
                bitmap.recycle();
            }
            File output;
            File temporary;
            AtomicInteger checks = new AtomicInteger();
            try (ExportFile export = ExportFile.create(directory, "stopped", 1, ".pdf");
                 PDDocument document = new PDDocument(MemoryUsageSetting.setupTempFileOnly().setTempDir(directory))) {
                output = export.getOutputFile();
                temporary = export.getTemporaryFile();
                assertThrows(IOException.class, () -> PdfPageWriter.append(document, page,
                    () -> checks.incrementAndGet() >= 4));
            }
            assertFalse(output.exists());
            assertFalse(temporary.exists());
        } finally {
            delete(directory);
        }
    }

    private static void delete(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
